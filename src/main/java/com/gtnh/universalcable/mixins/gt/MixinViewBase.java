package com.gtnh.universalcable.mixins.gt;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.hatch.IOView;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

@Mixin(value = MetaTileEntity.class, remap = false)
public abstract class MixinViewBase implements IOView.Binding {

    @Override
    @Accessor("mBaseMetaTileEntity")
    public abstract void uc$bind(IGregTechTileEntity tile);

    @Inject(method = "getColor", at = @At("HEAD"), cancellable = true)
    private void uc$inputColor(CallbackInfoReturnable<Byte> result) {
        if ((Object) this instanceof IOView view) result.setReturnValue(view.ioColor());
    }
}
