package com.gtnh.universalcable.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import appeng.api.implementations.parts.IPartCable;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import appeng.api.parts.SelectedPart;
import appeng.parts.PartPlacement;

import com.gtnh.universalcable.tile.CablePartHost;

@Mixin(value = PartPlacement.class, remap = false)
public abstract class MixinPartPlacement {

    // 侧面部件只尝试当前格，原生 ME 线仍能放在邻格。
    @Inject(method = "placeItemPart", at = @At("HEAD"), cancellable = true)
    private static void uc$place(ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        ForgeDirection side, CallbackInfoReturnable<Boolean> callback) {
        if (stack == null || !(stack.getItem() instanceof IPartItem item)
            || !(world.getTileEntity(x, y, z) instanceof CablePartHost host)
            || item.createPartFromItemStack(stack.copy()) instanceof IPartCable) return;
        if (!host.canAddPart(stack, side)) {
            if (world.isRemote) {
                String key = host.isConnectedTo(side) ? "uc.part.disconnect"
                    : host.getPart(side) != null ? "uc.part.occupied" : "uc.part.unsupported";
                player.addChatMessage(new ChatComponentTranslation(key));
            }
            callback.setReturnValue(true);
            return;
        }
        callback.setReturnValue(PartPlacement.tryPlace(stack, player, world, x, y, z, side, host));
    }

    @Inject(method = "wrenchLogic", at = @At("HEAD"), cancellable = true)
    private static void uc$wrench(EntityPlayer player, World world, int x, int y, int z, IPartHost host,
        SelectedPart selected, CallbackInfoReturnable<Boolean> callback) {
        if (!world.isRemote && host instanceof CablePartHost cable && !cable.canEdit(player)) {
            callback.setReturnValue(false);
        }
    }
}
