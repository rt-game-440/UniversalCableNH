package com.gtnh.universalcable.item;

import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 无线万用网络绑定器：
 * <ul>
 *   <li>潜行右键无线收发器：复制其无线频道</li>
 *   <li>普通右键无线收发器：一键粘贴绑定至同一无线频道</li>
 * </ul>
 */
public class ItemWirelessLinker extends Item {

    private static final String TAG_ID = "ch_id";
    private static final String TAG_NAME = "ch_name";

    public ItemWirelessLinker() {
        setUnlocalizedName("wireless_universal_linker");
        setTextureName(UniversalCableMod.MODID + ":wireless_linker");
        setMaxStackSize(1);
        setCreativeTab(CommonProxy.CREATIVE_TAB);
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // Forge 1.7.10 中客户端 onItemUseFirst 返回 true 会跳过发送 C08PacketPlayerBlockPlacement，
        // 必须返回 false 让服务端收到右键包后再拦截处理。
        if (world.isRemote) {
            return false;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileEntityWirelessTransceiver wt)) {
            return false;
        }

        if (player.isSneaking()) {
            UUID id = wt.getChannelId();
            if (id == null) {
                player.addChatMessage(new ChatComponentText(EnumChatFormatting.RED + "[万用线缆] 该收发器尚未绑定频道"));
                return true;
            }
            NBTTagCompound tag = stack.hasTagCompound() ? stack.getTagCompound() : new NBTTagCompound();
            tag.setString(TAG_ID, id.toString());
            tag.setString(TAG_NAME, wt.getChannelName());
            stack.setTagCompound(tag);
            player.addChatMessage(
                new ChatComponentText(EnumChatFormatting.GREEN + "[万用线缆] 已复制无线频道: " + wt.getChannelName()));
            return true;
        } else {
            if (!stack.hasTagCompound() || !stack.getTagCompound().hasKey(TAG_ID)) {
                player.addChatMessage(
                    new ChatComponentText(EnumChatFormatting.YELLOW + "[万用线缆] 请先潜行右键已配置的无线收发器复制频道"));
                return true;
            }
            UUID id = UUID.fromString(stack.getTagCompound().getString(TAG_ID));
            String name = stack.getTagCompound().getString(TAG_NAME);
            wt.bindToChannel(id, name);
            player.addChatMessage(
                new ChatComponentText(EnumChatFormatting.AQUA + "[万用线缆] 已将收发器绑定至无线频道: " + name));
            return true;
        }
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        return world.isRemote && world.getTileEntity(x, y, z) instanceof TileEntityWirelessTransceiver;
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.linker_usage"));
        if (stack.hasTagCompound() && stack.getTagCompound().hasKey(TAG_NAME)) {
            list.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                    "tooltip.gtnhuniversalcable.linker_bound",
                    stack.getTagCompound().getString(TAG_NAME)));
        }
    }
}
