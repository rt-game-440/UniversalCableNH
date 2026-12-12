package com.gtnh.universalcable.mixins.gt;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.hatch.UniversalHatch;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class MixinMultiIO {
    @org.spongepowered.asm.mixin.Unique
    private void uc$register(IGregTechTileEntity tile, int index, int mask, CallbackInfoReturnable<Boolean> result) {
        if (tile != null && tile.getMetaTileEntity() instanceof UniversalHatch hatch) {
            result.setReturnValue(hatch.attach((MTEMultiBlockBase) (Object) this, index, mask));
        }
    }

    @Inject(method = "clearHatches", at = @At("HEAD"))
    private void uc$detach(CallbackInfo ci) {
        MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        UniversalHatch.detach(machine, machine.mInputBusses);
        UniversalHatch.detach(machine, machine.mInputHatches);
        UniversalHatch.detach(machine, machine.mOutputBusses);
        UniversalHatch.detach(machine, machine.mOutputHatches);
    }

    // Unknown adders without an explicit IO role must not become universal positions.

    @Inject(method = "addInputToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addInput(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.ITEM_IN | UniversalHatch.FLUID_IN, result);
    }

    @Inject(method = "addOutputToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addOutput(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.ITEM_OUT | UniversalHatch.FLUID_OUT, result);
    }

    @Inject(method = "addInputBusToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addInputBus(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.ITEM_IN, result);
    }

    @Inject(method = "addOutputBusToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addOutputBus(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.ITEM_OUT, result);
    }

    @Inject(method = "addInputHatchToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addInputHatch(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.FLUID_IN, result);
    }

    @Inject(method = "addOutputHatchToMachineList", at = @At("HEAD"), cancellable = true)
    private void uc$addOutputHatch(IGregTechTileEntity tile, int index, CallbackInfoReturnable<Boolean> result) {
        uc$register(tile, index, UniversalHatch.FLUID_OUT, result);
    }
}
