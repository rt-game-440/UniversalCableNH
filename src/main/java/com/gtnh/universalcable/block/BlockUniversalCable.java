package com.gtnh.universalcable.block;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;

/**
 * 万用线缆方块（每个电压等级注册 1 个 Block，meta 0..4 对应 1x/2x/4x/8x/16x）。
 * 严格遵循 GT 导线连接规则：不自动乱连，使用 GT 剪线钳手动开关各面连接。
 */
public class BlockUniversalCable extends BlockContainer {

    private final CableTier tier;

    public BlockUniversalCable(CableTier tier) {
        super(Material.iron);
        this.tier = tier;
        setBlockName("universal_cable_" + tier.tierName.toLowerCase());
        setBlockTextureName(UniversalCableMod.MODID + ":universal_cable");
        setHardness(1.0F);
        setResistance(5.0F);
        setStepSound(soundTypeMetal);
        setCreativeTab(CommonProxy.CREATIVE_TAB);
    }

    public CableTier getTier() {
        return tier;
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileEntityUniversalCable();
    }

    @Override
    public int damageDropped(int meta) {
        return meta % CableSize.VALUES.length;
    }

    @Override
    @SideOnly(Side.CLIENT)
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        for (CableSize size : CableSize.VALUES) {
            list.add(new ItemStack(item, 1, size.ordinal()));
        }
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public int getRenderType() {
        return CommonProxy.cableRenderId;
    }

    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side, float hitX, float hitY, float hitZ, int meta) {
        return meta;
    }

    /**
     * 放置时默认仅连接玩家点击的附着面（与 GT 导线一致，不向四周自动乱连）。
     */
    public void onPlacedAgainstSide(World world, int x, int y, int z, ForgeDirection placedOnSide) {
        if (world.isRemote || placedOnSide == null || placedOnSide == ForgeDirection.UNKNOWN) return;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileEntityUniversalCable cable) {
            ForgeDirection connectDir = placedOnSide.getOpposite();
            cable.setConnected(connectDir, true);
            TileEntity neighbor = world
                .getTileEntity(x + connectDir.offsetX, y + connectDir.offsetY, z + connectDir.offsetZ);
            if (neighbor instanceof TileEntityUniversalCable other && cable.isColorCompatible(other)) {
                other.setConnected(connectDir.getOpposite(), true);
            }
            CableNetworkManager.INSTANCE.rebuildImmediate(cable);
        }
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, x, y, z, placer, stack);
        if (!world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityUniversalCable cable) {
                CableNetworkManager.INSTANCE.scheduleTopologyRebuild(cable);
            }
        }
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
        float hitY, float hitZ) {
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null) return false;

        // 兼容 GT 所有材质的剪线钳（Wire Cutter）
        if (GTUtility.isStackInList(held, GregTechAPI.sWireCutterList)) {
            if (!world.isRemote) {
                TileEntity te = world.getTileEntity(x, y, z);
                if (te instanceof TileEntityUniversalCable cable) {
                    ForgeDirection targetSide = GTUtility
                        .determineWrenchingSide(ForgeDirection.getOrientation(side), hitX, hitY, hitZ);
                    if (player.isSneaking()) {
                        targetSide = targetSide.getOpposite();
                    }
                    cable.toggleConnection(targetSide);
                    GTModHandler.damageOrDechargeItem(held, 1, 1000, player);
                    world.playSoundEffect(x + 0.5, y + 0.5, z + 0.5, "mob.sheep.shear", 0.6F, 1.2F);
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block neighborBlock) {
        super.onNeighborBlockChange(world, x, y, z, neighborBlock);
        if (!world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileEntityUniversalCable cable) {
                cable.onNeighborTileChanged();
            }
        }
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, int x, int y, int z) {
        int meta = world.getBlockMetadata(x, y, z);
        float t = CableSize.fromOrdinal(meta).thickness;
        float min = 0.5F - t / 2.0F;
        float max = 0.5F + t / 2.0F;

        float minX = min, minY = min, minZ = min;
        float maxX = max, maxY = max, maxZ = max;

        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileEntityUniversalCable cable) {
            if (cable.isConnectedTo(ForgeDirection.WEST)) minX = 0.0F;
            if (cable.isConnectedTo(ForgeDirection.EAST)) maxX = 1.0F;
            if (cable.isConnectedTo(ForgeDirection.DOWN)) minY = 0.0F;
            if (cable.isConnectedTo(ForgeDirection.UP)) maxY = 1.0F;
            if (cable.isConnectedTo(ForgeDirection.NORTH)) minZ = 0.0F;
            if (cable.isConnectedTo(ForgeDirection.SOUTH)) maxZ = 1.0F;
        }
        setBlockBounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB mask, List list,
        Entity collidingEntity) {
        setBlockBoundsBasedOnState(world, x, y, z);
        super.addCollisionBoxesToList(world, x, y, z, mask, list, collidingEntity);
    }
}
