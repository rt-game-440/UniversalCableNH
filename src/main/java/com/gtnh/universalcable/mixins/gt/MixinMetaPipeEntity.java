package com.gtnh.universalcable.mixins.gt;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTECable;

/** GT 在递归连接对面之前就写本端连接位，必须在写入前同时检查两端，含普通 GT 线发起的连接。 */
@Mixin(value = MetaPipeEntity.class, remap = false)
public abstract class MixinMetaPipeEntity {

    @Inject(method = "connect", at = @At("HEAD"), cancellable = true)
    private void uc$checkFaces(ForgeDirection side, CallbackInfoReturnable<Integer> cir) {
        if (!((Object) this instanceof MTECable cable) || side == ForgeDirection.UNKNOWN) return;
        IGregTechTileEntity base = cable.getBaseMetaTileEntity();
        if (base == null) return;
        if (cable instanceof MTEUniversalCable local && local.blockedForConnection(side)) {
            cir.setReturnValue(0);
            return;
        }
        if (base.getTileEntityAtSide(side) instanceof IGregTechTileEntity neighbor
            && neighbor.getMetaTileEntity() instanceof MTEUniversalCable remote) {
            ForgeDirection face = side.getOpposite();
            // 普通 GT 电缆可接到独立的隧道端口。GT 递归回连时上面的本端检查仍会阻止宿主接通。
            if (!(cable instanceof MTEUniversalCable) && remote.hasGtPort(face)) return;
            if (remote.blockedForConnection(face)) cir.setReturnValue(0);
        }
    }
}
