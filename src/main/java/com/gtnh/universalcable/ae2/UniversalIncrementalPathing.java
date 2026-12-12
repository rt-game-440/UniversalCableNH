package com.gtnh.universalcable.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;

/**
 * 万用频道域内的增量频道更新，每个 PathGridCache 持有一份。
 * <p>
 * AE2 在任意节点或连接变化后都会整网重算频道。万用入口下游的设备只要所在组已占用上游 1 个频道，
 * 挂上或拆下一台"叶子"设备（只有一条连接、连向已在万用域内的节点）就不会改变上游的分配：
 * 新设备必然获得频道，其它节点的 BFS 父子关系也不变（叶子不提供新路径）。此时只需
 * <ol>
 *   <li>为新设备设定父连接并占用 1 个频道（或扣除被拆设备的频道），</li>
 *   <li>沿父链向控制器方向修正 usedChannels，直到遇到仍保持 1 的万用节点，</li>
 *   <li>只对改动过的节点/连接执行 finalizeChannels。</li>
 * </ol>
 * 其余任何变化（控制器、线缆增删、成环、多方块、压缩频道、频道需求变化、外部调用 repath 等）
 * 或增量过程中发现组的上游占用需要变化，都返回 false，交给原版完整重算（它会重置所有节点状态）。
 */
public final class UniversalIncrementalPathing {

    private static final int MAX_WALK = 1 << 20;

    /** 被拆叶子设备：连接断开前登记的父节点、子节点与该连接承载的频道数。 */
    private static final class Removal {

        final GridNode parent, child;
        final int channels;

        Removal(GridNode parent, GridNode child, int channels) {
            this.parent = parent;
            this.child = child;
            this.channels = channels;
        }
    }

    private Set<GridNode> addedNodes = identitySet();
    private Set<GridNode> removedNodes = identitySet();
    private Set<GridConnection> addedConnections = identitySet();
    private List<Removal> removals = new ArrayList<>();
    private boolean nonLocal;
    /** 首个导致非局部的原因与最近一次回退完整重算的原因，便于实机测试和排查定位。 */
    private String nonLocalReason, fallbackReason;
    /** 上一次更新是否在有控制器的网格上算出了完整、自洽的频道状态。 */
    private boolean baselineValid;
    /** onUpdateTick 处理期间到来的变化无法确定是否已被本次计算覆盖，一律留给下一次完整重算。 */
    private boolean processing;

    private int channelsInUseDelta, channelsByBlocksDelta;
    private final Set<IPathItem> touched = identitySet();
    private final List<IPathItem> touchedOrder = new ArrayList<>();

    private static <T> Set<T> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    // ==================== 变化登记 ====================

    /** 来自非已知触发点的 repath()；仅在首次时取调用栈作说明。 */
    public void markExternalRepath() {
        if (nonLocal) return;
        StackTraceElement[] stack = new Throwable().getStackTrace();
        StringBuilder where = new StringBuilder("外部 repath()");
        for (int i = 2; i < Math.min(stack.length, 6); i++) where.append(" <- ").append(stack[i].getClassName())
            .append('.').append(stack[i].getMethodName());
        markNonLocal(where.toString());
    }

    private void markNonLocal(String reason) {
        if (!nonLocal) nonLocalReason = reason;
        nonLocal = true;
    }

    public void nodeAdded(IGridNode node) {
        if (processing) markNonLocal("更新期间新增节点");
        else if (!(node instanceof GridNode)) markNonLocal("非 GridNode 节点");
        else addedNodes.add((GridNode) node);
    }

    public void nodeRemoved(IGridNode node) {
        if (processing) markNonLocal("更新期间移除节点");
        else if (!(node instanceof GridNode)) markNonLocal("非 GridNode 节点");
        else removedNodes.add((GridNode) node);
    }

    public void connectionAdded(GridConnection connection) {
        if (processing) markNonLocal("更新期间新增连接");
        else addedConnections.add(connection);
    }

    /** 必须在连接从两端移除之前调用。 */
    public void connectionRemoved(GridConnection connection) {
        if (processing) markNonLocal("更新期间断开连接");
        if (nonLocal) return;
        if (addedConnections.contains(connection)) {
            markNonLocal("同一 tick 内新建又断开的连接");
            return;
        }
        // 寻路后连接的 a 端总是父节点、b 端是子节点；只接受 b 端为仅此一条连接的叶子
        GridNode parent = connection.a(), child = connection.b();
        int channels = ((IGridConnectionAccessor) connection).uc$getPendingUsedChannels();
        if (child.getConnections().size() != 1 || !isLeafCandidate(child) || channels < 0 || channels > 1) {
            markNonLocal("断开的连接下游不是叶子设备");
            return;
        }
        removals.add(new Removal(parent, child, channels));
    }

    private static boolean isLeafCandidate(GridNode node) {
        return !(node.getGridBlock() instanceof IUniversalChannelNode) && !node.hasFlag(GridFlags.MULTIBLOCK)
            && !node.hasFlag(GridFlags.COMPRESSED_CHANNEL);
    }

    // ==================== 处理 ====================

    /** 进入 onUpdateTick 的频道更新：取走已登记的变化，之后到来的变化留给下一次。 */
    public void beginProcessing() {
        processing = true;
        touched.clear();
        touchedOrder.clear();
        channelsInUseDelta = channelsByBlocksDelta = 0;
    }

    public void endProcessing(boolean fullUpdate, boolean baselineValidAfterFull) {
        if (fullUpdate) baselineValid = baselineValidAfterFull;
        processing = false;
        touched.clear();
        touchedOrder.clear();
    }

    /** 本次更新不具备增量条件（控制器状态等），已登记的变化交由随后的完整重算覆盖。 */
    public void discardPending(String reason) {
        addedNodes = identitySet();
        removedNodes = identitySet();
        addedConnections = identitySet();
        removals = new ArrayList<>();
        nonLocal = false;
        nonLocalReason = null;
        fallbackReason = reason;
    }

    /**
     * 尝试以增量方式完成本次更新。返回 false 时可能已改动部分节点的实时频道数，
     * 调用方必须随后执行原版完整重算（它会为所有节点重设父连接并清零重算）。
     */
    public boolean apply(IGrid grid) {
        Set<GridNode> added = addedNodes, removed = removedNodes;
        Set<GridConnection> addedConns = addedConnections;
        List<Removal> removedLeaves = removals;
        boolean wasNonLocal = nonLocal;
        String reason = nonLocalReason;
        addedNodes = identitySet();
        removedNodes = identitySet();
        addedConnections = identitySet();
        removals = new ArrayList<>();
        nonLocal = false;
        nonLocalReason = null;

        if (!baselineValid) return fallback("尚无完整重算基线");
        if (wasNonLocal) return fallback(reason);
        if (added.isEmpty() && removed.isEmpty()) return fallback("无节点增删");
        String invalid = validate(grid, added, removed, addedConns, removedLeaves);
        if (invalid != null) return fallback(invalid);

        for (Removal r : removedLeaves) {
            if (!removeLeaf(r)) return fallback("拆除后组的上游占用改变或父链异常");
        }
        for (GridNode node : added) {
            if (!addLeaf(node)) return fallback("挂上后组的上游占用改变或父链异常");
        }
        fallbackReason = null;
        return true;
    }

    private boolean fallback(String reason) {
        fallbackReason = reason;
        return false;
    }

    /** 最近一次 apply 回退完整重算的原因；最近一次为增量更新时为 null。 */
    public String getFallbackReason() {
        return fallbackReason;
    }

    /** 结构校验：返回 null 表示全部为可增量处理的叶子增删，否则返回原因。 */
    private static String validate(IGrid grid, Set<GridNode> added, Set<GridNode> removed, Set<GridConnection> addedConns,
        List<Removal> removedLeaves) {
        Set<GridNode> children = identitySet();
        for (Removal r : removedLeaves) {
            if (!removed.contains(r.child) || !children.add(r.child) || r.child.getGrid() == grid) return "拆除记录与节点移除不对应";
            if (removed.contains(r.parent) || added.contains(r.parent) || r.parent.getGrid() != grid) return "被拆设备的父节点也发生了变化";
            if (entryOf(r.parent) == null) return "被拆设备不在万用频道域内";
        }
        if (children.size() != removed.size()) return "存在非叶子节点被移除";

        if (addedConns.size() != added.size()) return "新增连接 " + addedConns.size() + " 条与新增节点 " + added.size() + " 个不对应";
        for (GridNode node : added) {
            if (removed.contains(node)) return "同一 tick 内新增又移除的节点";
            if (node.getGrid() != grid) return "新增节点已不在本网格";
            if (!isLeafCandidate(node)) return "新增节点为万用节点、多方块或压缩频道设备";
            Iterator<IGridConnection> it = node.getConnections().iterator();
            if (!it.hasNext()) return "新增节点没有连接";
            IGridConnection only = it.next();
            if (it.hasNext()) return "新增节点有多条连接";
            if (!addedConns.contains(only)) return "新增节点的连接未登记";
            GridNode parent = (GridNode) only.getOtherSide(node);
            if (added.contains(parent) || removed.contains(parent) || parent.getGrid() != grid) return "新增节点连向的节点也发生了变化";
            if (entryOf(parent) == null) return "新增节点不在万用频道域内";
        }
        return null;
    }

    private boolean removeLeaf(Removal r) {
        int c = r.channels;
        channelsInUseDelta -= c;
        channelsByBlocksDelta -= 2 * c; // 叶子节点与其父连接各计一次
        if (c == 0) return true;
        if (!propagate(r.parent, -c)) return false;
        return adjustDeviceCount(entryOf(r.parent), -1);
    }

    private boolean addLeaf(GridNode node) {
        GridConnection connection = (GridConnection) node.getConnections().iterator().next();
        GridNode parent = (GridNode) connection.getOtherSide(node);
        // 与 BFS 相同的顺序：先定连接方向（a 端为父），再由连接设定节点的父路径并继承万用入口
        connection.setControllerRoute(parent);
        node.setControllerRoute(connection);
        GridNode entry = entryOf(node);
        if (entry == null || connection.a() != parent) return false;

        int c = node.hasFlag(GridFlags.REQUIRE_CHANNEL) ? 1 : 0;
        setNode(node, c);
        setConnection(connection, c);
        channelsInUseDelta += c;
        channelsByBlocksDelta += 2 * c;
        if (c == 0) return true;
        if (!propagate(parent, c)) return false;
        return adjustDeviceCount(entry, 1);
    }

    /**
     * 子树频道数变化 delta 后，从 node 起沿父连接向控制器方向修正。普通节点直接加减；
     * 万用节点按子连接重新求和并钳到 0/1，不变即停止。顶层万用入口若要变化（组的上游占用改变）则失败。
     */
    private boolean propagate(GridNode node, int delta) {
        for (int guard = 0; guard < MAX_WALK; guard++) {
            GridNode entry = entryOf(node);
            if (entry == null) return false;
            IUniversalPathNode path = (IUniversalPathNode) node;
            int old = path.uc$getPendingChannels();
            int now;
            if (node.getGridBlock() instanceof IUniversalChannelNode) {
                if (node.hasFlag(GridFlags.REQUIRE_CHANNEL)) return false;
                now = childChannels(node) > 0 ? 1 : 0;
            } else {
                now = old + delta;
            }
            if (now < 0) return false;
            if (now == old) return true;
            if (entry == node) return false;
            setNode(node, now);
            channelsByBlocksDelta += now - old;
            delta = now - old;

            IPathItem route = node.getControllerRoute();
            if (!(route instanceof GridConnection) || ((GridConnection) route).b() != node) return false;
            GridConnection up = (GridConnection) route;
            setConnection(up, ((IGridConnectionAccessor) up).uc$getPendingUsedChannels() + delta);
            channelsByBlocksDelta += delta;
            node = up.a();
        }
        return false;
    }

    private static int childChannels(GridNode node) {
        int sum = 0;
        for (IGridConnection c : node.getConnections()) {
            GridConnection connection = (GridConnection) c;
            if (connection.a() == node) sum += ((IGridConnectionAccessor) connection).uc$getPendingUsedChannels();
        }
        return sum;
    }

    /** 维护 UniversalChannelStats：万用线缆改接线后组对象会重建，先把旧组键的计数迁到新组键。 */
    private static boolean adjustDeviceCount(GridNode entry, int delta) {
        if (entry == null || !(entry.getGridBlock() instanceof IUniversalChannelNode)) return false;
        Object key = ((IUniversalChannelNode) entry.getGridBlock()).getUniversalChannelGroupKey();
        Object groupKey = key != null ? key : entry;
        IUniversalPathNode path = (IUniversalPathNode) entry;
        Object previous = path.uc$getGroupKey();
        if (previous == null) return false;
        if (previous != groupKey) {
            if (!UniversalChannelStats.has(groupKey)) {
                UniversalChannelStats.recordDeviceCount(groupKey, UniversalChannelStats.getDeviceCount(previous));
            }
            path.uc$setGroupKey(groupKey);
        }
        UniversalChannelStats.adjustDeviceCount(groupKey, delta);
        return true;
    }

    private static GridNode entryOf(GridNode node) {
        return ((IUniversalPathNode) node).uc$getUniversalEntry();
    }

    private void setNode(GridNode node, int channels) {
        ((IUniversalPathNode) node).uc$setPendingChannels(channels);
        touch(node);
    }

    private void setConnection(GridConnection connection, int channels) {
        ((IGridConnectionAccessor) connection).uc$setPendingUsedChannels(channels);
        touch(connection);
    }

    private void touch(IPathItem item) {
        if (touched.add(item)) touchedOrder.add(item);
    }

    /** 只对改动过的节点与连接定稿（原版会遍历全网），由此发出的 MENetworkChannelsChanged 与原版一致。 */
    public void finalizeTouched() {
        for (IPathItem item : touchedOrder) item.finalizeChannels();
    }

    public int getChannelsInUseDelta() {
        return channelsInUseDelta;
    }

    public int getChannelsByBlocksDelta() {
        return channelsByBlocksDelta;
    }
}
