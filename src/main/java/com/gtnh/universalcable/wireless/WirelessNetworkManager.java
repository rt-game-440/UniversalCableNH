package com.gtnh.universalcable.wireless;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;

import appeng.api.AEApi;
import appeng.api.exceptions.FailedConnection;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;

/**
 * 无线万用网络运行时管理器：
 * <ul>
 *   <li>同一无线频道 UUID 下的所有在线节点共享同一个 {@link UniversalEnergyNetwork}（跨维度 O(1) 无损自适应分发）</li>
 *   <li>同一无线频道下的所有在线节点在 AE2 中通过星型 {@link IGridConnection} 互联，且整组仅占 1 个频道</li>
 *   <li>严格管理区块加载/卸载与节点销毁时的 AE2 连接清理，防止残留死连接</li>
 * </ul>
 */
public final class WirelessNetworkManager {

    public static final WirelessNetworkManager INSTANCE = new WirelessNetworkManager();

    private final Map<UUID, WirelessRuntimeGroup> groups = new HashMap<>();
    private final Set<TileEntityWirelessTransceiver> pendingInitNodes = Collections.newSetFromMap(
        new IdentityHashMap<>());

    private WirelessNetworkManager() {}

    public void scheduleInit(TileEntityWirelessTransceiver node) {
        if (node != null && !node.isInvalid() && node.getWorldObj() != null && !node.getWorldObj().isRemote) {
            pendingInitNodes.add(node);
        }
    }

    public void processPendingInits() {
        if (pendingInitNodes.isEmpty()) return;
        List<TileEntityWirelessTransceiver> batch = new ArrayList<>(pendingInitNodes);
        pendingInitNodes.clear();
        for (TileEntityWirelessTransceiver node : batch) {
            if (node.isNodeValid()) {
                // 若节点处于未加载期间整组频道已一键升级，先静默升级至目标等级再入网，杜绝混压烧毁。
                node.applyPendingUpgradeIfNeeded();
                node.getInternalGridNode();
                if (node.getChannelId() != null) {
                    registerNode(node.getChannelId(), node);
                }
            }
        }
    }

    public void registerNode(UUID channelId, TileEntityWirelessTransceiver node) {
        if (channelId == null || node == null || !node.isNodeValid()) return;
        WirelessRuntimeGroup group = groups.computeIfAbsent(channelId, id -> new WirelessRuntimeGroup(id, node));
        group.addNode(node);
    }

    public void unregisterNode(UUID channelId, TileEntityWirelessTransceiver node) {
        if (channelId == null || node == null) return;
        WirelessRuntimeGroup group = groups.get(channelId);
        if (group == null) return;
        group.removeNode(node);
        if (group.isEmpty()) {
            groups.remove(channelId);
        }
    }

    public UniversalEnergyNetwork getEnergyNetwork(UUID channelId) {
        WirelessRuntimeGroup group = groups.get(channelId);
        return group != null ? group.energyNetwork : null;
    }

    public int getOnlineNodeCount(UUID channelId) {
        WirelessRuntimeGroup group = groups.get(channelId);
        return group != null ? group.nodes.size() : 0;
    }

    public List<TileEntityWirelessTransceiver> getOnlineNodes(UUID channelId) {
        WirelessRuntimeGroup group = groups.get(channelId);
        if (group == null) return Collections.emptyList();
        List<TileEntityWirelessTransceiver> list = new ArrayList<>();
        for (TileEntityWirelessTransceiver node : group.nodes) {
            if (node.isNodeValid()) {
                list.add(node);
            }
        }
        return list;
    }

    /** 原地原子刷新无线频道运行期电网的电压等级，不中断 AE2 星型连接与电力传输。 */
    public void atomicUpgradeGroupTier(UUID channelId, CableTier targetTier) {
        WirelessRuntimeGroup group = groups.get(channelId);
        if (group != null && targetTier != null) {
            group.energyNetwork.atomicUpdateTier(targetTier);
        }
    }

    public List<String> getOnlineNodeDescriptions(UUID channelId) {
        WirelessRuntimeGroup group = groups.get(channelId);
        if (group == null) return Collections.emptyList();
        List<String> list = new ArrayList<>();
        for (TileEntityWirelessTransceiver node : group.nodes) {
            if (node.isNodeValid()) {
                int dim = node.getWorldObj().provider.dimensionId;
                list.add(
                    String.format(
                        "Dim %d (%d, %d, %d) [%s]",
                        dim,
                        node.xCoord,
                        node.yCoord,
                        node.zCoord,
                        node.getTier().tierName));
            }
        }
        return list;
    }

    public void markEndpointsDirty(UUID channelId) {
        WirelessRuntimeGroup group = groups.get(channelId);
        if (group != null) {
            group.energyNetwork.markEndpointsDirty();
        }
    }

    public void clearAll() {
        pendingInitNodes.clear();
        for (WirelessRuntimeGroup group : groups.values()) {
            group.destroyAllAEConnections();
        }
        groups.clear();
    }

    private static final class WirelessRuntimeGroup {

        final UUID channelId;
        final UniversalEnergyNetwork energyNetwork;
        final Set<TileEntityWirelessTransceiver> nodes = new LinkedHashSet<>();
        final Map<TileEntityWirelessTransceiver, IGridConnection> aeConnections = new IdentityHashMap<>();
        TileEntityWirelessTransceiver aeHub;

        WirelessRuntimeGroup(UUID channelId, TileEntityWirelessTransceiver firstNode) {
            this.channelId = channelId;
            this.energyNetwork = new UniversalEnergyNetwork(firstNode.getTier());
        }

        boolean isEmpty() {
            return nodes.isEmpty();
        }

        void addNode(TileEntityWirelessTransceiver node) {
            if (!nodes.add(node)) return;
            List<ICableNode> burned = energyNetwork.setNodesAndValidateTiers(nodes);
            for (ICableNode b : burned) {
                if (b instanceof TileEntityWirelessTransceiver wt) {
                    nodes.remove(wt);
                    disconnectAE(wt);
                }
            }
            if (nodes.contains(node)) {
                CableNetworkManager.INSTANCE.markActiveThisTick(energyNetwork);
                connectAE(node);
            }
        }

        void removeNode(TileEntityWirelessTransceiver node) {
            if (!nodes.remove(node)) return;
            if (node == aeHub) {
                destroyAllAEConnections();
                aeHub = null;
                rebuildAEStar();
            } else {
                disconnectAE(node);
            }
            energyNetwork.setNodesAndValidateTiers(nodes);
        }

        private void connectAE(TileEntityWirelessTransceiver node) {
            IGridNode target = node.getInternalGridNode();
            if (target == null) return;
            if (aeHub == null || !aeHub.isNodeValid()) {
                aeHub = node;
                return;
            }
            if (aeHub == node) return;
            IGridNode hubGrid = aeHub.getInternalGridNode();
            if (hubGrid == null) return;
            try {
                IGridConnection conn = AEApi.instance().createGridConnection(hubGrid, target);
                aeConnections.put(node, conn);
            } catch (FailedConnection e) {
                UniversalCableMod.LOG.debug("Skipping duplicate/failed wireless AE connection: {}", e.getMessage());
            }
        }

        private void disconnectAE(TileEntityWirelessTransceiver node) {
            IGridConnection conn = aeConnections.remove(node);
            if (conn != null) {
                conn.destroy();
            }
        }

        private void destroyAllAEConnections() {
            for (IGridConnection conn : aeConnections.values()) {
                if (conn != null) {
                    conn.destroy();
                }
            }
            aeConnections.clear();
        }

        private void rebuildAEStar() {
            for (TileEntityWirelessTransceiver node : nodes) {
                if (node.isNodeValid()) {
                    connectAE(node);
                }
            }
        }
    }
}
