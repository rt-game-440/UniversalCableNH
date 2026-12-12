package com.gtnh.universalcable.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.tile.TileEntityUniversalCable;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * 全局万用线缆网络管理器：
 * <ul>
 *   <li>零 Tick TE 配合集中式活跃网络表：空闲网络完全休眠，每 tick 0 开销</li>
 *   <li>事件驱动拓扑重建（仅在放置/破坏/剪线钳连接/区块加载卸载时触发）</li>
 * </ul>
 */
public final class CableNetworkManager {

    public static final CableNetworkManager INSTANCE = new CableNetworkManager();

    private final Set<UniversalEnergyNetwork> activeNetworksThisTick = Collections.newSetFromMap(
        new IdentityHashMap<>());
    private final Set<TileEntityUniversalCable> pendingRebuildCables = Collections.newSetFromMap(
        new IdentityHashMap<>());

    private CableNetworkManager() {}

    public void markActiveThisTick(UniversalEnergyNetwork network) {
        if (network != null) {
            activeNetworksThisTick.add(network);
        }
    }

    public void scheduleTopologyRebuild(TileEntityUniversalCable cable) {
        if (cable != null && !cable.isInvalid() && cable.getWorldObj() != null && !cable.getWorldObj().isRemote) {
            pendingRebuildCables.add(cable);
        }
    }

    public void clearAll() {
        activeNetworksThisTick.clear();
        pendingRebuildCables.clear();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            com.gtnh.universalcable.wireless.WirelessNetworkManager.INSTANCE.processPendingInits();
            if (!pendingRebuildCables.isEmpty()) {
                List<TileEntityUniversalCable> batch = new ArrayList<>(pendingRebuildCables);
                pendingRebuildCables.clear();
                Set<TileEntityUniversalCable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
                for (TileEntityUniversalCable seed : batch) {
                    if (!seed.isNodeValid()) continue;
                    seed.startParts();
                    if (visited.contains(seed)) {
                        continue;
                    }
                    seed.getGridNode(ForgeDirection.UNKNOWN);
                    rebuildConnectedComponent(seed, visited);
                }
            }
        } else if (event.phase == TickEvent.Phase.END) {
            if (!activeNetworksThisTick.isEmpty()) {
                for (UniversalEnergyNetwork net : activeNetworksThisTick) {
                    net.onTickReset();
                }
                activeNetworksThisTick.clear();
            }
        }
    }

    /**
     * 立即重建指定线缆所在的连通分量（可在剪线钳操作后同步调用，确保混接过压烧毁立竿见影）。
     */
    public void rebuildImmediate(TileEntityUniversalCable seed) {
        if (seed == null || seed.isInvalid() || seed.getWorldObj() == null || seed.getWorldObj().isRemote) {
            return;
        }
        Set<TileEntityUniversalCable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        rebuildConnectedComponent(seed, visited);
    }

    private void rebuildConnectedComponent(TileEntityUniversalCable seed, Set<TileEntityUniversalCable> globalVisited) {
        Set<TileEntityUniversalCable> component = new LinkedHashSet<>();
        Queue<TileEntityUniversalCable> queue = new ArrayDeque<>();
        queue.add(seed);
        component.add(seed);
        globalVisited.add(seed);

        while (!queue.isEmpty()) {
            TileEntityUniversalCable current = queue.poll();
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (!current.isConnectedTo(side)) continue;
                TileEntity neighbor = current.getWorldObj()
                    .getTileEntity(
                        current.xCoord + side.offsetX,
                        current.yCoord + side.offsetY,
                        current.zCoord + side.offsetZ);
                if (neighbor instanceof TileEntityUniversalCable other && !other.isInvalid()) {
                    if (other.isConnectedTo(side.getOpposite()) && current.isColorCompatible(other)) {
                        if (component.add(other)) {
                            globalVisited.add(other);
                            queue.add(other);
                        }
                    }
                }
            }
        }

        UniversalEnergyNetwork network = new UniversalEnergyNetwork(seed.getTier());
        List<ICableNode> burned = network.setNodesAndValidateTiers(component);

        for (ICableNode node : network.getNodes()) {
            if (node instanceof TileEntityUniversalCable cable) {
                cable.setEnergyNetwork(network);
                pendingRebuildCables.remove(cable);
            }
        }

        // 若发生了混接烧毁，剩余存活线缆可能已被切分成多个独立连通块，下一 tick 自动拆分
        if (!burned.isEmpty()) {
            for (ICableNode node : network.getNodes()) {
                if (node instanceof TileEntityUniversalCable cable) {
                    scheduleTopologyRebuild(cable);
                }
            }
        }
    }
}
