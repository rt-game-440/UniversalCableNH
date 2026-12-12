package com.gtnh.universalcable.network;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import com.gtnh.universalcable.wireless.WirelessNetworkManager;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * 无线万用收发器电网的全局 tick 驱动：处理待初始化的无线节点，并在 tick 末重置本 tick 活跃电网的计量。
 * 有线万用线缆是 GT 原生线缆，不经过这里。
 */
public final class CableNetworkManager {

    public static final CableNetworkManager INSTANCE = new CableNetworkManager();

    private final Set<UniversalEnergyNetwork> activeNetworksThisTick = Collections
        .newSetFromMap(new IdentityHashMap<>());

    private CableNetworkManager() {}

    public void markActiveThisTick(UniversalEnergyNetwork network) {
        if (network != null) {
            activeNetworksThisTick.add(network);
        }
    }

    public void clearAll() {
        activeNetworksThisTick.clear();
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            WirelessNetworkManager.INSTANCE.processPendingInits();
        } else if (event.phase == TickEvent.Phase.END && !activeNetworksThisTick.isEmpty()) {
            for (UniversalEnergyNetwork net : activeNetworksThisTick) {
                net.onTickReset();
            }
            activeNetworksThisTick.clear();
        }
    }
}
