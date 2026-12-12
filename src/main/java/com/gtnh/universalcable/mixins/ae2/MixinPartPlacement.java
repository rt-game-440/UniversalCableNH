package com.gtnh.universalcable.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.CablePartHost;

import appeng.api.implementations.parts.IPartCable;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.parts.SelectedPart;
import appeng.parts.PartPlacement;

@Mixin(value = PartPlacement.class, remap = false)
public abstract class MixinPartPlacement {

    @Inject(method = "getExistingHost", at = @At("HEAD"), cancellable = true)
    private static void uc$ignoreOrdinaryPipes(TileEntity tile, CallbackInfoReturnable<IPartHost> callback) {
        if (tile instanceof CablePartHost host && host.uc$cable() == null) callback.setReturnValue(null);
    }

    // 侧面部件只尝试当前格，原生 ME 线仍能放在邻格。
    @Inject(method = "placeItemPart", at = @At("HEAD"), cancellable = true)
    private static void uc$place(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        ForgeDirection side, CallbackInfoReturnable<Boolean> callback) {
        if (stack == null || !(stack.getItem() instanceof IPartItem item)
            || !(world.getTileEntity(x, y, z) instanceof CablePartHost host) || host.uc$cable() == null
            || item.createPartFromItemStack(stack.copy()) instanceof IPartCable) return;
        if (!host.canAddPart(stack, side)) {
            callback.setReturnValue(true);
            return;
        }
        callback.setReturnValue(PartPlacement.tryPlace(stack, player, world, x, y, z, side, host));
    }

    @Inject(method = "wrenchLogic", at = @At("HEAD"), cancellable = true)
    private static void uc$wrench(EntityPlayer player, World world, int x, int y, int z, IPartHost host,
        SelectedPart selected, CallbackInfoReturnable<Boolean> callback) {
        if (host instanceof CablePartHost cable && (cable.uc$cable() == null || selected.part == null
            || (!world.isRemote && !cable.uc$cable().canEdit(player)))) {
            callback.setReturnValue(false);
        }
    }
}
