package com.gtnh.universalcable.mixins.gt;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

import gregtech.common.gui.modularui.hatch.MTEHatchInputMEGui;

@Mixin(value = MTEHatchInputMEGui.class, remap = false)
public abstract class MixinFluidPanel {
    // MUI2 uses a container-wide registry for nested panels, not a per-parent namespace.
    @ModifyConstant(method = "*", constant = @Constant(stringValue = "configPanel"), require = 2)
    private String uc$fluidSettings(String name) {
        return (Object) this instanceof com.gtnh.universalcable.hatch.IOView.FluidPage ? "ucFluidConfig" : name;
    }
}
