package com.gtnh.universalcable.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.wireless.WirelessNetworkManager;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 万用电网的全局调度：
 * <ul>
 * <li>有线万用线缆的连通分量构建（事件驱动：连接/染色变化后下一 tick 重建并执行混接烧线规则，其余情况注电时惰性构建）；</li>
 * <li>无线收发器的待初始化处理；</li>
 * <li>tick 末只重置本 tick 活跃过的电网计量，空闲电网零开销。</li>
 * </ul>
 */
public final class CableNetworkManager {

    public static final CableNetworkManager INSTANCE = new CableNetworkManager();

    private final Set<UniversalEnergyNetwork> activeNetworksThisTick = Collections
        .newSetFromMap(new IdentityHashMap<>());
    private final Set<MTEUniversalCable> pendingRebuild = Collections.newSetFromMap(new IdentityHashMap<>());

    /** 最近一次相连 GT 线缆拓扑变化的服务器 tick（与 GT Node.mCreationTime 同源），用于判定 GT 节点图是否过期。 */
    private int gtTopologyStamp;

    private CableNetworkManager() {}

    public void markActiveThisTick(UniversalEnergyNetwork network) {
        if (network != null) {
            activeNetworksThisTick.add(network);
        }
    }

    public void scheduleTopologyRebuild(MTEUniversalCable cable) {
        if (cable != null) pendingRebuild.add(cable);
    }

    public void replacePendingRebuild(MTEUniversalCable oldCable, MTEUniversalCable newCable) {
        if (oldCable != null && pendingRebuild.remove(oldCable) && newCable != null) {
            pendingRebuild.add(newCable);
        }
    }

    /** 收集与 seed 双向相连的整串已加载万用线缆（与电网洪泛规则一致）。 */
    public List<MTEUniversalCable> collectConnectedCables(MTEUniversalCable seed) {
        if (seed == null || !seed.isNodeValid()) return Collections.emptyList();
        final int maxNodes = 65536;
        Set<MTEUniversalCable> component = new LinkedHashSet<>();
        Queue<MTEUniversalCable> queue = new ArrayDeque<>();
        component.add(seed);
        queue.add(seed);
        while (!queue.isEmpty() && component.size() < maxNodes) {
            MTEUniversalCable current = queue.poll();
            IGregTechTileEntity base = current.getBaseMetaTileEntity();
            if (base == null) continue;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (!current.isConnectedAtSide(side)) continue;
                if (base.getTileEntityAtSide(side) instanceof IGregTechTileEntity other
                    && other.getMetaTileEntity() instanceof MTEUniversalCable next
                    && next.isConnectedAtSide(side.getOpposite())
                    && next.isNodeValid()
                    && component.add(next)) {
                    queue.add(next);
                    if (component.size() >= maxNodes) break;
                }
            }
        }
        return new ArrayList<>(component);
    }

    public void markGtTopologyChanged() {
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null) gtTopologyStamp = server.getTickCounter();
    }

    public int getGtTopologyStamp() {
        return gtTopologyStamp;
    }

    public void clearAll() {
        activeNetworksThisTick.clear();
        pendingRebuild.clear();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            WirelessNetworkManager.INSTANCE.processPendingInits();
            if (!pendingRebuild.isEmpty()) {
                List<MTEUniversalCable> batch = new ArrayList<>(pendingRebuild);
                pendingRebuild.clear();
                for (MTEUniversalCable cable : batch) {
                    if (cable.isNodeValid() && cable.getEnergyNetwork() == null) rebuildImmediate(cable);
                }
            }
        } else if (event.phase == TickEvent.Phase.END && !activeNetworksThisTick.isEmpty()) {
            // 最后一次传输后的空闲 tick 还需清零一次，否则面板会一直显示上次读数。
            activeNetworksThisTick.removeIf(net -> {
                net.onTickReset();
                return net.getLastTickTransferredEU() == 0L;
            });
        }
    }

    /** 以 seed 为起点洪泛双向相连的万用线缆，构建一张新电网并执行混接电压校验。 */
    public void rebuildImmediate(MTEUniversalCable seed) {
        if (seed == null || !seed.isNodeValid()) return;
        Set<MTEUniversalCable> component = new LinkedHashSet<>();
        Queue<MTEUniversalCable> queue = new ArrayDeque<>();
        component.add(seed);
        queue.add(seed);
        while (!queue.isEmpty()) {
            MTEUniversalCable current = queue.poll();
            IGregTechTileEntity base = current.getBaseMetaTileEntity();
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (!current.isConnectedAtSide(side)) continue;
                if (base.getTileEntityAtSide(side) instanceof IGregTechTileEntity other
                    && other.getMetaTileEntity() instanceof MTEUniversalCable next
                    && next.isConnectedAtSide(side.getOpposite())
                    && next.isNodeValid()
                    && component.add(next)) {
                    queue.add(next);
                }
            }
        }

        UniversalEnergyNetwork network = new UniversalEnergyNetwork(seed.getTier());
        List<ICableNode> burned = network.setNodesAndValidateTiers(component);
        for (ICableNode node : network.getNodes()) {
            if (node instanceof MTEUniversalCable cable) {
                cable.setEnergyNetwork(network);
                pendingRebuild.remove(cable);
            }
        }
        // 混接烧毁后幸存线缆可能已断成多块，下一 tick 重新拆分
        if (!burned.isEmpty()) {
            for (ICableNode node : network.getNodes()) {
                if (node instanceof MTEUniversalCable cable) {
                    cable.setEnergyNetwork(null);
                    pendingRebuild.add(cable);
                }
            }
        }
    }
}
