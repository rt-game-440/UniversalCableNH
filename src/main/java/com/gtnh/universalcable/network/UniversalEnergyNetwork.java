package com.gtnh.universalcable.network;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 万用线缆核心电网：
 * <ul>
 *   <li>无损传输（0 线损）</li>
 *   <li>自带“有源变压器”自适应降压/升压：以目标机器安全电压注入，永不炸机、永不输不进去电</li>
 *   <li>不同电压等级混接时：立即过压烧毁所有低电压线缆，只保留最高电压一方</li>
 *   <li>同电压不同内径混接时：短板校验（网络最大安培 = 网内最细线缆内径），超流烧毁所有额定安培不足的细线</li>
 *   <li>事件驱动缓存消费端点 + O(1) 短板校验，堆再多线缆也不卡服</li>
 * </ul>
 */
public class UniversalEnergyNetwork {

    private final Set<ICableNode> nodes = new LinkedHashSet<>();
    private final List<IEnergyEndpoint> endpoints = new ArrayList<>();
    private final List<IEnergyEndpoint> gridEndpoints = new ArrayList<>();

    private CableTier networkTier;
    private int minAmperage = Integer.MAX_VALUE;
    private boolean endpointsDirty = true;

    /**
     * 本 tick 已经流经网络的总 EU（用于短板超流判定与 WAILA 吞吐统计）。
     */
    private long transferredEUThisTick = 0L;
    private long lastTickTransferredEU = 0L;

    /**
     * 源端按整数安培扣电时可能产生的不足 1 包的微余量（严格守恒，不刷电、不丢电）。
     */
    private long residualEU = 0L;

    /**
     * 轮询游标，保证多台机器公平分配电力。
     */
    private int roundRobinCursor = 0;

    /**
     * 当前是否处于分发重入中（防止循环连接或嵌套注入导致死循环）。
     */
    private boolean dispatching = false;

    public UniversalEnergyNetwork(CableTier initialTier) {
        this.networkTier = initialTier;
    }

    public CableTier getNetworkTier() {
        return networkTier;
    }

    public int getMinAmperage() {
        return minAmperage == Integer.MAX_VALUE ? 0 : minAmperage;
    }

    public long getMaxThroughputPerTick() {
        if (networkTier == null || minAmperage == Integer.MAX_VALUE) {
            return 0L;
        }
        return networkTier.maxVoltage * (long) minAmperage;
    }

    public long getLastTickTransferredEU() {
        return lastTickTransferredEU;
    }

    public long getTransferredEUThisTick() {
        return transferredEUThisTick;
    }

    public long getResidualEU() {
        return residualEU;
    }

    public int getNodeCount() {
        return nodes.size();
    }

    public Set<ICableNode> getNodes() {
        return nodes;
    }

    public void markEndpointsDirty() {
        this.endpointsDirty = true;
    }

    /**
     * 每 tick 结束/开始时由全局调度器调用一次（仅对本 tick 活跃过的网络调用）。
     */
    public void onTickReset() {
        this.lastTickTransferredEU = this.transferredEUThisTick;
        this.transferredEUThisTick = 0L;
    }

    /**
     * 将一批相连节点加入网络，并立即执行混接电压校验：
     * 若存在不同电压等级，烧毁所有低于最高电压的线缆，只留下最高电压一方。
     *
     * @return 被烧毁的节点列表（方便外部触发拓扑重建或清理）
     */
    public List<ICableNode> setNodesAndValidateTiers(Collection<? extends ICableNode> newNodes) {
        nodes.clear();
        for (ICableNode node : newNodes) {
            if (node != null && node.isNodeValid()) {
                nodes.add(node);
            }
        }
        return enforceSingleHighestTier();
    }

    /**
     * 增量添加一个节点并执行混接电压校验。
     */
    public List<ICableNode> addNodeAndValidate(ICableNode node) {
        if (node == null || !node.isNodeValid()) {
            return new ArrayList<>();
        }
        nodes.add(node);
        return enforceSingleHighestTier();
    }

    /**
     * 强制执行“不同电压等级线缆直接相连时，烧毁所有更低电压的线缆，仅保留最高电压一方”。
     */
    public List<ICableNode> enforceSingleHighestTier() {
        List<ICableNode> burned = new ArrayList<>();
        if (nodes.isEmpty()) {
            networkTier = null;
            minAmperage = Integer.MAX_VALUE;
            endpointsDirty = true;
            return burned;
        }

        CableTier highest = null;
        for (ICableNode node : nodes) {
            if (!node.isNodeValid()) continue;
            if (highest == null || node.getTier().maxVoltage > highest.maxVoltage) {
                highest = node.getTier();
            }
        }

        if (highest == null) {
            nodes.clear();
            networkTier = null;
            minAmperage = Integer.MAX_VALUE;
            endpointsDirty = true;
            return burned;
        }

        this.networkTier = highest;

        for (ICableNode node : new ArrayList<>(nodes)) {
            if (!node.isNodeValid()) {
                nodes.remove(node);
                continue;
            }
            if (node.getTier().maxVoltage < highest.maxVoltage) {
                nodes.remove(node);
                burned.add(node);
                node.onBurnout(ICableNode.BurnoutReason.OVERVOLTAGE_MIXED_TIER);
            }
        }

        recalculateMinAmperage();
        endpointsDirty = true;
        return burned;
    }

    private void recalculateMinAmperage() {
        int minA = Integer.MAX_VALUE;
        for (ICableNode node : nodes) {
            if (node.isNodeValid() && node.getSize().amperage < minA) {
                minA = node.getSize().amperage;
            }
        }
        this.minAmperage = minA;
    }

    private void rebuildEndpointsIfNeeded() {
        if (!endpointsDirty) return;
        endpoints.clear();
        gridEndpoints.clear();
        Set<Object> grids = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ICableNode node : nodes) {
            if (node.isNodeValid()) {
                node.collectEndpoints(endpoints);
                IEnergyEndpoint grid = node.gridEndpoint();
                if (grid != null && grids.add(grid.getTargetIdentity())) {
                    gridEndpoints.add(grid);
                }
            }
        }
        endpointsDirty = false;
        if (roundRobinCursor >= endpoints.size()) {
            roundRobinCursor = 0;
        }
    }

    /**
     * 外部电源向网络注入电能的主入口。
     *
     * @param sourceVoltage  源端电压（EU/p）
     * @param sourceAmperage 源端提供的安培数
     * @param sourceIdentity 源端方块/TE 标识（防止自回环），可为 null
     * @return 实际从源端消耗的安培数
     */
    public long injectEnergy(long sourceVoltage, long sourceAmperage, Object sourceIdentity) {
        if (dispatching || sourceVoltage <= 0 || sourceAmperage <= 0 || nodes.isEmpty() || networkTier == null) {
            return 0L;
        }

        // 1. 过压检查：若源电压高于线缆最高承受电压，全网烧毁
        if (sourceVoltage > networkTier.maxVoltage) {
            burnAllNodes(ICableNode.BurnoutReason.OVERVOLTAGE_INPUT);
            return 0L;
        }

        rebuildEndpointsIfNeeded();
        if (endpoints.isEmpty() && gridEndpoints.isEmpty() && residualEU <= 0) {
            return 0L;
        }

        dispatching = true;
        try {
            long maxOfferedFromSource = safeMultiply(sourceVoltage, sourceAmperage);
            long totalAvailableEU = safeAdd(residualEU, maxOfferedFromSource);
            long remainingEU = totalAvailableEU;

            int count = endpoints.size();
            if (count > 0) {
                int start = roundRobinCursor % count;
                int nextCursor = start;
                for (int offset = 0; offset < count && remainingEU > 0; offset++) {
                    int idx = (start + offset) % count;
                    nextCursor = (idx + 1) % count;
                    IEnergyEndpoint ep = endpoints.get(idx);
                    if (!ep.isValid()) {
                        endpointsDirty = true;
                        continue;
                    }
                    if (sourceIdentity != null && ep.getTargetIdentity() == sourceIdentity) {
                        continue;
                    }
                    if (!ep.needsEnergy()) {
                        continue;
                    }

                    long delivered = deliverAdaptive(ep, remainingEU, sourceVoltage);
                    if (delivered > 0) {
                        remainingEU -= delivered;
                    }
                }
                roundRobinCursor = nextCursor;
            }

            // ME 网络只吃机器用剩的电，且限制在最细线缆的剩余额定功率内：充 AE 储能本身不会烧线
            long headroom = getMaxThroughputPerTick() - transferredEUThisTick - (totalAvailableEU - remainingEU);
            for (IEnergyEndpoint grid : gridEndpoints) {
                long available = Math.min(remainingEU, headroom);
                if (available <= 0) break;
                if (!grid.isValid()) {
                    endpointsDirty = true;
                    continue;
                }
                long delivered = deliverAdaptive(grid, available, sourceVoltage);
                remainingEU -= delivered;
                headroom -= delivered;
            }

            long totalDelivered = totalAvailableEU - remainingEU;
            if (totalDelivered <= 0) {
                return 0L;
            }

            // 优先消耗上一轮残留的微余量，不足部分再按整安培从电源扣取
            long neededFromSourceEU = Math.max(0L, totalDelivered - residualEU);
            long usedSourceAmps = neededFromSourceEU == 0L
                ? 0L
                : (neededFromSourceEU + sourceVoltage - 1L) / sourceVoltage;
            if (usedSourceAmps > sourceAmperage) {
                usedSourceAmps = sourceAmperage;
            }

            long drawnFromSourceEU = safeMultiply(usedSourceAmps, sourceVoltage);
            residualEU = (residualEU + drawnFromSourceEU) - totalDelivered;
            if (residualEU < 0L) {
                residualEU = 0L;
            }

            transferredEUThisTick = safeAdd(transferredEUThisTick, totalDelivered);

            // 2. 短板超流检查（O(1)）：若本 tick 总吞吐超过 voltage * minAmperage，烧毁所有额定安培不足的细线
            checkBottleneckOvercurrent();

            return usedSourceAmps;
        } finally {
            dispatching = false;
        }
    }

    /**
     * 自适应变压注入单个端点：永远不超过目标的 getMaxInputVoltage()，彻底避免爆炸与电压不匹配。
     */
    private long deliverAdaptive(IEnergyEndpoint ep, long availableEU, long sourceVoltage) {
        long targetMaxV = ep.getPacketVoltage(sourceVoltage);
        long targetMaxA = ep.getMaxInputAmperage();
        long demandEU = ep.getDemandedEU();
        if (targetMaxV <= 0 || targetMaxA <= 0 || demandEU <= 0) {
            return 0L;
        }

        long capEU = Math.min(availableEU, demandEU);
        long totalDelivered = 0L;

        // 先按目标额定电压送整包
        long fullAmps = Math.min(targetMaxA, capEU / targetMaxV);
        if (fullAmps > 0) {
            long acceptedAmps = ep.injectEnergy(targetMaxV, fullAmps);
            if (acceptedAmps > 0) {
                long sent = safeMultiply(acceptedAmps, targetMaxV);
                totalDelivered += sent;
                capEU -= sent;
                targetMaxA -= acceptedAmps;
            }
        }

        // 若还有零头（< targetMaxV）且目标支持任意低压包且还有剩余安培额度，把零头补齐
        if (capEU > 0 && targetMaxA > 0 && ep.acceptsPartialVoltage()) {
            long partialV = Math.min(capEU, targetMaxV);
            long accepted = ep.injectEnergy(partialV, 1L);
            if (accepted > 0) {
                totalDelivered += partialV;
            }
        }

        return totalDelivered;
    }

    /**
     * 短板超流校验：若本 tick 吞吐量超过网内最细线缆的承载功率（voltage * minAmperage），
     * 烧毁所有额定功率不足以承载当前吞吐的细线。
     */
    private void checkBottleneckOvercurrent() {
        if (networkTier == null || minAmperage == Integer.MAX_VALUE) {
            return;
        }
        long bottleneckMaxEU = safeMultiply(networkTier.maxVoltage, minAmperage);
        if (transferredEUThisTick <= bottleneckMaxEU) {
            return;
        }

        long requiredAmps = (transferredEUThisTick + networkTier.maxVoltage - 1L) / networkTier.maxVoltage;
        List<ICableNode> toBurn = new ArrayList<>();
        for (ICableNode node : nodes) {
            if (!node.isNodeValid() || node.getSize().amperage < requiredAmps) {
                toBurn.add(node);
            }
        }
        for (ICableNode node : toBurn) {
            nodes.remove(node);
            if (node.isNodeValid()) {
                node.onBurnout(ICableNode.BurnoutReason.OVERCURRENT_BOTTLENECK);
            }
        }
        recalculateMinAmperage();
        endpointsDirty = true;
    }

    private void burnAllNodes(ICableNode.BurnoutReason reason) {
        List<ICableNode> copy = new ArrayList<>(nodes);
        nodes.clear();
        endpoints.clear();
        gridEndpoints.clear();
        minAmperage = Integer.MAX_VALUE;
        endpointsDirty = true;
        for (ICableNode node : copy) {
            if (node.isNodeValid()) {
                node.onBurnout(reason);
            }
        }
    }

    private static long safeMultiply(long a, long b) {
        if (a <= 0 || b <= 0) return 0L;
        if (a > Long.MAX_VALUE / b) return Long.MAX_VALUE;
        return a * b;
    }

    private static long safeAdd(long a, long b) {
        long res = a + b;
        if (((a ^ res) & (b ^ res)) < 0) {
            return Long.MAX_VALUE;
        }
        return res;
    }
}
