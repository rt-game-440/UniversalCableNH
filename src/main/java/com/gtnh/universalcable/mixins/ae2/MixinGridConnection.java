package com.gtnh.universalcable.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import com.gtnh.universalcable.ae2.IGridConnectionAccessor;

import appeng.me.GridConnection;

@Mixin(value = GridConnection.class, remap = false)
public abstract class MixinGridConnection implements IGridConnectionAccessor {

    @Shadow
    int usedChannels;

    @Override
    public int uc$getPendingUsedChannels() {
        return this.usedChannels;
    }
}
