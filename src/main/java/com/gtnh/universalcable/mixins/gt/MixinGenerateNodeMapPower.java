package com.gtnh.universalcable.mixins.gt;

import net.minecraft.tileentity.TileEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import gregtech.api.graphs.GenerateNodeMapPower;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * GT 电网节点图遍历到万用线缆时不再把它当作管道继续深入，而是当作一个用电端点（经 IEnergyConnected 注入）。
 * 这样普通 GT 线缆送来的电由万用网络接管并自适应降压，而不是被 GT 直接按线路电压送到万用线缆另一侧的机器。
 */
@Mixin(value = GenerateNodeMapPower.class, remap = false)
public abstract class MixinGenerateNodeMapPower {

    @Inject(method = "isPipe", at = @At("RETURN"), cancellable = true)
    private void uc$universalCableIsConsumer(TileEntity te, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && te instanceof IGregTechTileEntity gt
            && gt.getMetaTileEntity() instanceof MTEUniversalCable) {
            cir.setReturnValue(false);
        }
    }
}
