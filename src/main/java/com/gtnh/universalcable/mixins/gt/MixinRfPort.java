package com.gtnh.universalcable.mixins.gt;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;

import com.gtnh.universalcable.ae2.CablePartHost;

import cofh.api.energy.IEnergyReceiver;
import gregtech.api.metatileentity.BaseMetaPipeEntity;

@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class MixinRfPort implements CablePartHost, IEnergyReceiver {

    @Override
    public boolean canConnectEnergy(ForgeDirection side) {
        return getPart(side) instanceof IEnergyReceiver port && port.canConnectEnergy(side);
    }

    @Override
    public int receiveEnergy(ForgeDirection side, int amount, boolean simulate) {
        return getPart(side) instanceof IEnergyReceiver port ? port.receiveEnergy(side, amount, simulate) : 0;
    }

    @Override
    public int getEnergyStored(ForgeDirection side) {
        return getPart(side) instanceof IEnergyReceiver port ? port.getEnergyStored(side) : 0;
    }

    @Override
    public int getMaxEnergyStored(ForgeDirection side) {
        return getPart(side) instanceof IEnergyReceiver port ? port.getMaxEnergyStored(side) : 0;
    }
}
