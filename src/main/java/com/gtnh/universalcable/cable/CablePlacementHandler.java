package com.gtnh.universalcable.cable;

import net.minecraftforge.event.world.BlockEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * GT 管道没有归属者，这里在玩家放置万用线缆时记下 AE2 安全归属，等同原生 ME 线缆的放置者。
 */
public final class CablePlacementHandler {

    public static final CablePlacementHandler INSTANCE = new CablePlacementHandler();

    private CablePlacementHandler() {}

    @SubscribeEvent
    public void onPlace(BlockEvent.PlaceEvent event) {
        if (event.world.isRemote || event.player == null) return;
        if (event.world.getTileEntity(event.x, event.y, event.z) instanceof IGregTechTileEntity tile
            && tile.getMetaTileEntity() instanceof MTEUniversalCable cable) {
            cable.setOwner(event.player);
        }
    }
}
