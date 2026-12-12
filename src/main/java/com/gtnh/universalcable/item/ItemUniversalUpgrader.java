package com.gtnh.universalcable.item;

import java.util.List;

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
import com.gtnh.universalcable.upgrade.UniversalUpgradeService;
import com.gtnh.universalcable.upgrade.UpgradeGuiFactory;

import appeng.api.features.INetworkEncodable;
import appeng.tile.misc.TileSecurity;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 万用升级工具：
 * <ul>
 * <li>右键有线万用线缆或无线万用收发器：打开升级面板，预览整串线缆 / 同频道收发器与库存，一键无损切换至目标等级；</li>
 * <li>潜行右键 AE2 ME 安全终端（或放入安全终端编码槽）：将工具绑定至该 ME 网络，在目标未连 ME 时也可直接扣除/返还物品。</li>
 * </ul>
 */
public class ItemUniversalUpgrader extends Item implements INetworkEncodable {

    private static final String TAG_ENC_KEY = "encryptionKey";

    public ItemUniversalUpgrader() {
        setUnlocalizedName("universal_upgrade_tool");
        setTextureName(UniversalCableMod.MODID + ":universal_upgrader");
        setMaxStackSize(1);
        setCreativeTab(CommonProxy.CREATIVE_TAB);
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        // Forge 1.7.10 中客户端 onItemUseFirst 返回 true 会短路跳过发送 C08PacketPlayerBlockPlacement，
        // 导致服务端永远收不到交互包；因此客户端必须返回 false，仅在服务端拦截并执行。
        if (world.isRemote) {
            return false;
        }

        TileEntity te = world.getTileEntity(x, y, z);

        // 潜行右键 ME 安全终端：一键绑定远程 ME 网络
        if (player.isSneaking() && te instanceof TileSecurity security) {
            long key = security.getLocatableSerial();
            setEncryptionKey(stack, String.valueOf(key), "");
            player.addChatMessage(
                new ChatComponentText(
                    EnumChatFormatting.AQUA + "[万用线缆] "
                        + StatCollector.translateToLocal("msg.gtnhuniversalcable.upgrader.me_bound")));
            return true;
        }

        // 右键有线万用线缆或无线万用收发器：打开 ModularUI2 升级预览面板
        if (UniversalUpgradeService.isUpgradeableTarget(world, x, y, z)) {
            UpgradeGuiFactory.INSTANCE.open(player, x, y, z);
            return true;
        }

        return false;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if (!world.isRemote) return false;
        TileEntity te = world.getTileEntity(x, y, z);
        if (player.isSneaking() && te instanceof TileSecurity) return true;
        return UniversalUpgradeService.isUpgradeableTarget(world, x, y, z);
    }

    @Override
    public String getEncryptionKey(ItemStack item) {
        if (item == null || !item.hasTagCompound()) return null;
        String key = item.getTagCompound().getString(TAG_ENC_KEY);
        return key.isEmpty() ? null : key;
    }

    @Override
    public void setEncryptionKey(ItemStack item, String encKey, String name) {
        if (item == null) return;
        NBTTagCompound tag = item.hasTagCompound() ? item.getTagCompound() : new NBTTagCompound();
        if (encKey == null || encKey.isEmpty()) {
            tag.removeTag(TAG_ENC_KEY);
        } else {
            tag.setString(TAG_ENC_KEY, encKey);
        }
        item.setTagCompound(tag);
    }

    public boolean isLinkedToMe(ItemStack stack) {
        String key = getEncryptionKey(stack);
        return key != null && !key.isEmpty();
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.upgrader_usage"));
        list.add(
            EnumChatFormatting.GRAY + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.upgrader_me_hint"));
        if (isLinkedToMe(stack)) {
            list.add(
                EnumChatFormatting.GREEN + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.upgrader_bound"));
        } else {
            list.add(
                EnumChatFormatting.DARK_GRAY
                    + StatCollector.translateToLocal("tooltip.gtnhuniversalcable.upgrader_unbound"));
        }
    }
}
