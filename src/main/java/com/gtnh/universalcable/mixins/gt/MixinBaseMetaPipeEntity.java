package com.gtnh.universalcable.mixins.gt;

import java.util.ArrayList;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.CablePartHost;
import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.parts.p2p.IPartGT5Power;
import gregtech.api.GregTechAPI;
import gregtech.api.metatileentity.BaseMetaPipeEntity;

/**
 * 让 GT 管道方块实体对 AE2 可见：仅当内部 MetaTileEntity 是万用线缆时才返回节点，其余 GT 管道行为不变。
 */
@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class MixinBaseMetaPipeEntity implements IGridHost, CablePartHost {

    /** 由 GT 保留覆盖板及其它 NBT，只把旧管道自身的掉落 ID 归一化。 */
    @Inject(method = "getDrops", at = @At("RETURN"))
    private void uc$canonicalDrop(CallbackInfoReturnable<ArrayList<ItemStack>> cir) {
        var cable = uc$cable();
        if (cable == null || cable.size == UniversalCables.STANDARD) return;
        for (ItemStack drop : cir.getReturnValue()) {
            if (drop.getItem() == Item.getItemFromBlock(GregTechAPI.sBlockMachines)
                && drop.getItemDamage() == UniversalCables.id(cable.tier, cable.size)) {
                drop.setItemDamage(UniversalCables.id(cable.tier, UniversalCables.STANDARD));
            }
        }
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        MTEUniversalCable cable = uc$cable();
        return cable == null ? null : cable.getGridNode(dir);
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        MTEUniversalCable cable = uc$cable();
        return cable == null ? AECableType.NONE : cable.getCableConnectionType(dir);
    }

    @Override
    public void securityBreak() {
        MTEUniversalCable cable = uc$cable();
        if (cable != null) cable.securityBreak();
    }

    /** GT 管道默认不声明受电面；万用线缆在已连接面受电，供 GT 节点图把它识别为用电端点。 */
    @Inject(method = "inputEnergyFrom(Lnet/minecraftforge/common/util/ForgeDirection;)Z", at = @At("HEAD"), cancellable = true)
    private void uc$inputEnergyFrom(ForgeDirection side, CallbackInfoReturnable<Boolean> cir) {
        MTEUniversalCable cable = uc$cable();
        if (cable != null) cir.setReturnValue(cable.acceptsEnergyFrom(side));
    }

    @Inject(
        method = "inputEnergyFrom(Lnet/minecraftforge/common/util/ForgeDirection;Z)Z",
        at = @At("HEAD"),
        cancellable = true)
    private void uc$inputEnergyFromWait(ForgeDirection side, boolean waitForActive,
        CallbackInfoReturnable<Boolean> cir) {
        MTEUniversalCable cable = uc$cable();
        if (cable != null) cir.setReturnValue(cable.acceptsEnergyFrom(side));
    }

    @Inject(method = "canMoveFluidOnSide", at = @At("HEAD"), cancellable = true)
    private void uc$fluid(ForgeDirection side, Fluid fluid, boolean fill, CallbackInfoReturnable<Boolean> cir) {
        // GT 的管道互连接检查不适用于独立的 AE 流体端口。
        if (uc$cable() != null && uc$cable().fluidPort(side) != null) cir.setReturnValue(true);
    }

    @Inject(method = "outputsEnergyTo(Lnet/minecraftforge/common/util/ForgeDirection;)Z", at = @At("HEAD"), cancellable = true)
    private void uc$output(ForgeDirection side, CallbackInfoReturnable<Boolean> cir) {
        if (getPart(side) instanceof IPartGT5Power port) cir.setReturnValue(port.outputsEnergy());
    }

    @Inject(method = "outputsEnergyTo(Lnet/minecraftforge/common/util/ForgeDirection;Z)Z", at = @At("HEAD"), cancellable = true)
    private void uc$outputWait(ForgeDirection side, boolean wait, CallbackInfoReturnable<Boolean> cir) {
        uc$output(side, cir);
    }
}
