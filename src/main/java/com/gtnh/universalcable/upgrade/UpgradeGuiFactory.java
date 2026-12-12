package com.gtnh.universalcable.upgrade;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.PacketBuffer;

import com.cleanroommc.modularui.api.IGuiHolder;
import com.cleanroommc.modularui.factory.AbstractUIFactory;
import com.cleanroommc.modularui.factory.GuiManager;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.gtnh.universalcable.UniversalCableMod;

/**
 * 万用升级工具专属的 ModularUI2 坐标面板工厂，避免侵入 GT 管道或无线收发器自身的默认方块 GUI。
 */
public final class UpgradeGuiFactory extends AbstractUIFactory<PosGuiData> {

    public static final UpgradeGuiFactory INSTANCE = new UpgradeGuiFactory();

    private static final IGuiHolder<PosGuiData> HOLDER = UpgradePanel::create;

    private UpgradeGuiFactory() {
        super(UniversalCableMod.MODID + ":upgrader");
    }

    public void open(EntityPlayer player, int x, int y, int z) {
        EntityPlayerMP mp = verifyServerSide(player);
        PosGuiData data = new PosGuiData(mp, x, y, z);
        GuiManager.open(this, data, mp);
    }

    @Override
    public IGuiHolder<PosGuiData> getGuiHolder(PosGuiData data) {
        return HOLDER;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player, PosGuiData data) {
        if (player == null || data == null || player.worldObj == null) return false;
        if (data.getSquaredDistance(player) > 64.0) return false;
        return UniversalUpgradeService.isUpgradeableTarget(player.worldObj, data.getX(), data.getY(), data.getZ());
    }

    @Override
    public void writeGuiData(PosGuiData data, PacketBuffer buffer) {
        buffer.writeVarIntToBuffer(data.getX());
        buffer.writeVarIntToBuffer(data.getY());
        buffer.writeVarIntToBuffer(data.getZ());
    }

    @Override
    public PosGuiData readGuiData(EntityPlayer player, PacketBuffer buffer) {
        int x = buffer.readVarIntFromBuffer();
        int y = buffer.readVarIntFromBuffer();
        int z = buffer.readVarIntFromBuffer();
        return new PosGuiData(player, x, y, z);
    }
}
