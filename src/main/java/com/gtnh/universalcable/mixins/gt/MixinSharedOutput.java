package com.gtnh.universalcable.mixins.gt;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.hatch.IOView;

import appeng.me.helpers.AENetworkProxy;
import gregtech.common.tileentities.machines.outputme.base.MTEHatchOutputMEBase;

@Mixin(value = MTEHatchOutputMEBase.class, remap = false)
public abstract class MixinSharedOutput {
    @Shadow @Final private MTEHatchOutputMEBase.Environment<?> env;

    @Inject(method = "getProxy", at = @At("HEAD"), cancellable = true)
    private void uc$sharedProxy(CallbackInfoReturnable<AENetworkProxy> result) {
        if (env instanceof IOView view) result.setReturnValue(view.host().getProxy());
    }
}
