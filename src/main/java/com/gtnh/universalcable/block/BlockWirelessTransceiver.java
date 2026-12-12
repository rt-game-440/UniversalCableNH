package com.gtnh.universalcable.block;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import com.cleanroommc.modularui.factory.GuiFactories;
import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.item.ItemUniversalUpgrader;
import com.gtnh.universalcable.item.ItemWirelessLinker;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.wireless.WirelessNetworkStorage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 无线万用收发器方块（meta 0..7 对应 IV ~ UMV 共 8 档）。
 */
public class BlockWirelessTransceiver extends BlockContainer {

    public BlockWirelessTransceiver() {
        super(Material.iron);
        setBlockName("wireless_universal_transceiver");
        setBlockTextureName(UniversalCableMod.MODID + ":wireless_transceiver");
        setHardness(3.0F);
        setResistance(10.0F);
        setStepSound(soundTypeMetal);
        setCreativeTab(CommonProxy.CREATIVE_TAB);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileEntityWirelessTransceiver();
    }

    @Override
    public int damageDropped(int meta) {
        return meta % CableTier.VALUES.length;
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        for (CableTier tier : CableTier.VALUES) {
            list.add(new ItemStack(item, 1, tier.ordinal()));
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getRenderColor(int meta) {
        return CableTier.fromOrdinal(meta).colorRgb;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int colorMultiplier(IBlockAccess world, int x, int y, int z) {
        return CableTier.fromOrdinal(world.getBlockMetadata(x, y, z)).colorRgb;
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, x, y, z, placer, stack);
        if (!world.isRemote && placer instanceof EntityPlayer player) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityWirelessTransceiver wt) {
                wt.setOwner(player);
            }
        }
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
        float hitY, float hitZ) {
        ItemStack held = player.getCurrentEquippedItem();
        if (held != null
            && (held.getItem() instanceof ItemWirelessLinker || held.getItem() instanceof ItemUniversalUpgrader)) {
            return false;
        }
        if (!world.isRemote) {
            GuiFactories.tileEntity().open(player, x, y, z);
        }
        return true;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        if (!world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityWirelessTransceiver wt && wt.getChannelId() != null) {
                WirelessNetworkStorage.get().removeNode(wt.getChannelId(), world.provider.dimensionId, x, y, z);
            }
        }
        super.breakBlock(world, x, y, z, block, meta);
    }

    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block neighborBlock) {
        super.onNeighborBlockChange(world, x, y, z, neighborBlock);
        if (!world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityWirelessTransceiver wt) {
                wt.onNeighborTileChanged();
            }
        }
    }
}
