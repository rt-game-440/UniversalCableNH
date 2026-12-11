package com.gtnh.universalcable.block;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class ItemBlockUniversalCable extends ItemBlock {

    public ItemBlockUniversalCable(Block block) {
        super(block);
        setHasSubtypes(true);
        setMaxDamage(0);
    }

    @Override
    public int getMetadata(int damage) {
        return damage % CableSize.VALUES.length;
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        CableSize size = CableSize.fromOrdinal(stack.getItemDamage());
        return field_150939_a.getUnlocalizedName() + "." + size.suffix;
    }

    @Override
    public boolean placeBlockAt(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ, int metadata) {
        boolean placed = super.placeBlockAt(stack, player, world, x, y, z, side, hitX, hitY, hitZ, metadata);
        if (placed && !world.isRemote && field_150939_a instanceof BlockUniversalCable cableBlock) {
            cableBlock.onPlacedAgainstSide(world, x, y, z, ForgeDirection.getOrientation(side));
        }
        return placed;
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        if (!(field_150939_a instanceof BlockUniversalCable block)) return;
        CableTier tier = block.getTier();
        CableSize size = CableSize.fromOrdinal(stack.getItemDamage());
        long maxPower = tier.maxVoltage * (long) size.amperage;

        list.add(
            EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                "tooltip.gtnhuniversalcable.voltage",
                String.format("%,d", tier.maxVoltage),
                tier.tierName));
        list.add(
            EnumChatFormatting.YELLOW + StatCollector.translateToLocalFormatted(
                "tooltip.gtnhuniversalcable.amperage",
                size.amperage,
                String.format("%,d", maxPower)));
        list.add(EnumChatFormatting.GREEN + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.adaptive"));
        list.add(EnumChatFormatting.LIGHT_PURPLE + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.ae2"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.cutter"));
        list.add(EnumChatFormatting.RED + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.mix_warning"));
    }
}
