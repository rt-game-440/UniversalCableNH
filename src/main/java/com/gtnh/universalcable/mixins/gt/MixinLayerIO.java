package com.gtnh.universalcable.mixins.gt;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.hatch.UniversalHatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.common.tileentities.machines.multi.MTEDistillationTower;

@Mixin(value = MTEDistillationTower.class, remap = false)
public abstract class MixinLayerIO {
    @Shadow protected int mHeight;
    @Shadow @Final protected List<List<MTEHatchOutput>> mOutputHatchesByLayer;

    @Inject(method = "checkMachine", at = @At("HEAD"))
    private void uc$detachLayers(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        for (var layer : mOutputHatchesByLayer) UniversalHatch.detach((MTEMultiBlockBase) (Object) this, layer);
    }

    @Inject(method = "addLayerOutputHatch", at = @At("HEAD"), cancellable = true)
    private void uc$layer(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        if (tile == null || !(tile.getMetaTileEntity() instanceof UniversalHatch hatch)) return;
        if (mHeight <= 0 || tile.isDead()) {
            result.setReturnValue(false);
            return;
        }
        while (mOutputHatchesByLayer.size() < mHeight) mOutputHatchesByLayer.add(new ArrayList<>());
        result.setReturnValue(hatch.attachLayer((MTEMultiBlockBase) (Object) this, index,
            mOutputHatchesByLayer.get(mHeight - 1)));
    }
}
