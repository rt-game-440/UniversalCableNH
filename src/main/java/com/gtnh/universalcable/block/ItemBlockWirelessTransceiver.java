package com.gtnh.universalcable.block;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class ItemBlockWirelessTransceiver extends ItemBlock {

    public ItemBlockWirelessTransceiver(Block block) {
        super(block);
        setHasSubtypes(true);
        setMaxDamage(0);
    }

    @Override
    public int getMetadata(int damage) {
        return damage % CableTier.VALUES.length;
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        CableTier tier = CableTier.fromOrdinal(stack.getItemDamage());
        return field_150939_a.getUnlocalizedName() + "." + tier.tierName.toLowerCase();
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        CableTier tier = CableTier.fromOrdinal(stack.getItemDamage());
        long maxPower = tier.maxVoltage * (long) CableSize.X16.amperage;
        list.add(
            EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                "tooltip.gtnhuniversalcable.voltage",
                String.format("%,d", tier.maxVoltage),
                tier.tierName));
        list.add(
            EnumChatFormatting.YELLOW + StatCollector.translateToLocalFormatted(
                "tooltip.gtnhuniversalcable.wireless_cap",
                String.format("%,d", maxPower)));
        list.add(EnumChatFormatting.GREEN + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.wireless_desc"));
        list.add(EnumChatFormatting.LIGHT_PURPLE + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.ae2"));
    }
}
