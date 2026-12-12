package com.gtnh.universalcable.mixins.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.items.MetaBaseItem;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.common.items.behaviors.BehaviourWireCutter;

/** GT 的剪线钳会优先对 IPartHost 打开 AE 重命名器；管道必须继续走 GT 的九宫格选面。 */
@Mixin(value = BehaviourWireCutter.class, remap = false)
public abstract class MixinBehaviourWireCutter {

    @Inject(method = "onItemUseFirst", at = @At("HEAD"), cancellable = true)
    private void uc$keepGtTool(MetaBaseItem item, ItemStack stack, EntityPlayer player, World world, int x, int y, int z,
        ForgeDirection side, float hx, float hy, float hz, CallbackInfoReturnable<Boolean> cir) {
        if (world.getTileEntity(x, y, z) instanceof BaseMetaPipeEntity) cir.setReturnValue(false);
    }
}
