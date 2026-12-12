package com.gtnh.universalcable.mixins.gt;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;

import com.gtnh.universalcable.ae2.CablePartHost;

import buildcraft.api.transport.IPipeConnection;
import buildcraft.api.transport.IPipeTile.PipeType;
import gregtech.api.metatileentity.BaseMetaPipeEntity;

@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class MixinBuildCraftPort implements CablePartHost, IPipeConnection {

    @Override
    public ConnectOverride overridePipeConnection(PipeType type, ForgeDirection side) {
        return getPart(side) instanceof IPipeConnection port ? port.overridePipeConnection(type, side)
            : ConnectOverride.DEFAULT;
    }
}
