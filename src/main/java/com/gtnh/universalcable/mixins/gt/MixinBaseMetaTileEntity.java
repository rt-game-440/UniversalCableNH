package com.gtnh.universalcable.mixins.gt;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;

/**
 * GT 机器不再以相邻的万用线缆为根生成电网节点图：万用线缆的传电由自己的网络负责，GT 节点图对它无用。
 * （若以万用线缆为根，节点图会因其不再被视为管道而退化，故在源头跳过。）
 */
@Mixin(value = BaseMetaTileEntity.class, remap = false)
public abstract class MixinBaseMetaTileEntity {

    @Redirect(
        method = "generatePowerNodes",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/metatileentity/BaseMetaPipeEntity;getConnections()B"))
    private byte uc$skipUniversalCableRoot(BaseMetaPipeEntity pipe) {
        return pipe.getMetaTileEntity() instanceof MTEUniversalCable ? 0 : pipe.getConnections();
    }
}
