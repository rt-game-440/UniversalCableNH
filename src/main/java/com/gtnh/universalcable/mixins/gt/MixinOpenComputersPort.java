package com.gtnh.universalcable.mixins.gt;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;

import com.gtnh.universalcable.ae2.CablePartHost;

import gregtech.api.metatileentity.BaseMetaPipeEntity;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.SidedEnvironment;

@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class MixinOpenComputersPort implements CablePartHost, SidedEnvironment {

    @Override
    public Node sidedNode(ForgeDirection side) {
        return getPart(side) instanceof SidedEnvironment port ? port.sidedNode(side) : null;
    }

    @Override
    public boolean canConnect(ForgeDirection side) {
        return getPart(side) instanceof SidedEnvironment port && port.canConnect(side);
    }
}
