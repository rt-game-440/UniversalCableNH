package com.gtnh.universalcable.mixins.gt;

import java.util.Arrays;
import java.util.Map;

import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.hatch.UniversalHatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.IGTHatchAdder;

@Mixin(value = HatchElementBuilder.class, remap = false)
public abstract class MixinHatchBuilder {
    @Shadow private IGTHatchAdder<Object> mAdder;

    @Inject(method = "anyOf", at = @At("RETURN"))
    private void uc$any(IHatchElement<?>[] roles, CallbackInfoReturnable<?> result) {
        uc$wrap(Arrays.asList(roles));
    }

    @Inject(method = "atLeast(Ljava/util/Map;)Lgregtech/api/util/HatchElementBuilder;", at = @At("RETURN"))
    private void uc$atLeast(Map<?, ?> roles, CallbackInfoReturnable<?> result) {
        uc$wrap(roles.keySet());
    }

    @Unique
    private void uc$wrap(Iterable<?> roles) {
        int allowed = 0;
        for (Object role : roles) {
            if (role == HatchElement.InputBus) allowed |= UniversalHatch.ITEM_IN;
            if (role == HatchElement.InputHatch) allowed |= UniversalHatch.FLUID_IN;
            if (role == HatchElement.OutputBus) allowed |= UniversalHatch.ITEM_OUT;
            if (role == HatchElement.OutputHatch) allowed |= UniversalHatch.FLUID_OUT;
        }
        if (allowed == 0) return;
        int mask = allowed;
        IGTHatchAdder<Object> original = mAdder;
        mAdder = (controller, tile, index) -> {
            if (controller instanceof MTEMultiBlockBase multi && tile != null
                && tile.getMetaTileEntity() instanceof UniversalHatch hatch) {
                return hatch.attach(multi, index, mask);
            }
            return original.apply(controller, tile, index);
        };
    }
}
