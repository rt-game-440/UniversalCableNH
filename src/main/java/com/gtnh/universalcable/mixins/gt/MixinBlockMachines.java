package com.gtnh.universalcable.mixins.gt;

import java.util.EnumSet;
import java.util.List;

import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.CablePartHost;
import com.gtnh.universalcable.ae2.CableParts;
import com.gtnh.universalcable.cable.UniversalCables;

import gregtech.api.items.GTGenericBlock;
import gregtech.common.blocks.BlockMachines;

/** 方块级查询仍优先保留 GT 的结果，仅叠加实际安装的 AE 部件。 */
@Mixin(BlockMachines.class)
public abstract class MixinBlockMachines extends GTGenericBlock {

    protected MixinBlockMachines() { super(null, null, Material.iron); }

    /** GT 默认枚举全部非空 MTE 槽位，创造栏和 NEI 只列出正式线缆。 */
    @Inject(method = "getSubBlocks", at = @At("RETURN"), require = 0)
    private void uc$hideLegacy(Item item, CreativeTabs tab, List<ItemStack> items, CallbackInfo ci) {
        items.removeIf(stack -> stack != null && stack.getItem() == item && UniversalCables.isLegacy(stack.getItemDamage()));
    }

    @Unique
    private static CableParts uc$parts(IBlockAccess world, int x, int y, int z) {
        return world.getTileEntity(x, y, z) instanceof CablePartHost host ? host.uc$parts() : null;
    }

    @Override
    public MovingObjectPosition collisionRayTrace(World world, int x, int y, int z, Vec3 start, Vec3 end) {
        MovingObjectPosition hit = super.collisionRayTrace(world, x, y, z, start, end);
        CableParts parts = uc$parts(world, x, y, z);
        if (parts == null) return hit;
        for (var box : parts.getSelectedBoundingBoxesFromPool(false, false, null, true)) {
            var candidate = box.offset(x, y, z).calculateIntercept(start, end);
            if (candidate != null && (hit == null || start.squareDistanceTo(candidate.hitVec) < start.squareDistanceTo(hit.hitVec))) {
                hit = new MovingObjectPosition(x, y, z, candidate.sideHit, candidate.hitVec);
            }
        }
        return hit;
    }

    @Override
    public boolean isLadder(IBlockAccess world, int x, int y, int z, EntityLivingBase entity) {
        CableParts parts = uc$parts(world, x, y, z);
        return parts != null && parts.isLadder(entity) || super.isLadder(world, x, y, z, entity);
    }

    @Inject(method = "isProvidingWeakPower", at = @At("RETURN"), cancellable = true)
    private void uc$weak(IBlockAccess world, int x, int y, int z, int face, CallbackInfoReturnable<Integer> cir) {
        CableParts parts = uc$parts(world, x, y, z);
        if (parts != null) cir.setReturnValue(Math.max(cir.getReturnValueI(),
            parts.isProvidingWeakPower(ForgeDirection.getOrientation(face).getOpposite())));
    }

    @Inject(method = "isProvidingStrongPower", at = @At("RETURN"), cancellable = true)
    private void uc$strong(IBlockAccess world, int x, int y, int z, int face, CallbackInfoReturnable<Integer> cir) {
        CableParts parts = uc$parts(world, x, y, z);
        if (parts != null) cir.setReturnValue(Math.max(cir.getReturnValueI(),
            parts.isProvidingStrongPower(ForgeDirection.getOrientation(face).getOpposite())));
    }

    @Inject(method = "canConnectRedstone", remap = false, at = @At("RETURN"), cancellable = true)
    private void uc$redstone(IBlockAccess world, int x, int y, int z, int face, CallbackInfoReturnable<Boolean> cir) {
        CableParts parts = uc$parts(world, x, y, z);
        if (parts == null || cir.getReturnValueZ()) return;
        EnumSet<ForgeDirection> sides = switch (face) {
            case 0 -> EnumSet.of(ForgeDirection.NORTH);
            case 1 -> EnumSet.of(ForgeDirection.EAST);
            case 2 -> EnumSet.of(ForgeDirection.SOUTH);
            case 3 -> EnumSet.of(ForgeDirection.WEST);
            default -> EnumSet.of(ForgeDirection.UP, ForgeDirection.DOWN);
        };
        cir.setReturnValue(parts.canConnectRedstone(sides));
    }

    @Inject(method = "isSideSolid", remap = false, at = @At("RETURN"), cancellable = true)
    private void uc$solid(IBlockAccess world, int x, int y, int z, ForgeDirection side, CallbackInfoReturnable<Boolean> cir) {
        CableParts parts = uc$parts(world, x, y, z);
        if (parts != null && parts.isSolidOnSide(side)) cir.setReturnValue(true);
    }

    @Inject(method = "getLightValue", remap = false, at = @At("RETURN"), cancellable = true)
    private void uc$light(IBlockAccess world, int x, int y, int z, CallbackInfoReturnable<Integer> cir) {
        CableParts parts = uc$parts(world, x, y, z);
        if (parts != null) cir.setReturnValue(Math.max(cir.getReturnValueI(), parts.getLightValue()));
    }
}
