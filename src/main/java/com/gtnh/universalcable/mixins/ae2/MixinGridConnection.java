package com.gtnh.universalcable.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.gtnh.universalcable.ae2.IGridConnectionAccessor;
import com.gtnh.universalcable.ae2.IUniversalPathingCache;

import appeng.api.networking.pathing.IPathingGrid;
import appeng.me.GridConnection;

/** 暴露实时 usedChannels，并把连接增删通知给 PathGridCache 的增量寻路（替代其中无差别的 repath）。 */
@Mixin(value = GridConnection.class, remap = false)
public abstract class MixinGridConnection implements IGridConnectionAccessor {

    @Shadow
    int usedChannels;

    @Override
    public int uc$getPendingUsedChannels() {
        return this.usedChannels;
    }

    @Override
    public void uc$setPendingUsedChannels(int channels) {
        this.usedChannels = channels;
    }

    @Redirect(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lappeng/api/networking/pathing/IPathingGrid;repath()V"))
    private void uc$repathOnConnect(IPathingGrid grid) {
        if (grid instanceof IUniversalPathingCache) {
            ((IUniversalPathingCache) grid).uc$onConnectionAdded((GridConnection) (Object) this);
        } else {
            grid.repath();
        }
    }

    @Redirect(
        method = "destroy",
        at = @At(value = "INVOKE", target = "Lappeng/api/networking/pathing/IPathingGrid;repath()V"))
    private void uc$repathOnDestroy(IPathingGrid grid) {
        if (grid instanceof IUniversalPathingCache) {
            ((IUniversalPathingCache) grid).uc$onConnectionRemoved((GridConnection) (Object) this);
        } else {
            grid.repath();
        }
    }
}
