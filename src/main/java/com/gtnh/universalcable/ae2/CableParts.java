package com.gtnh.universalcable.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.cable.MTEUniversalCable;

import appeng.api.AEApi;
import appeng.api.exceptions.FailedConnection;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.util.AEColor;
import appeng.parts.CableBusContainer;
import appeng.parts.layers.LayerISidedInventory;

/** 侧面仍由 AE 原生容器管理，唯独中心节点由 GT 线缆提供。 */
public final class CableParts extends CableBusContainer {

    private final MTEUniversalCable cable;
    private int light;
    // 原生层为多个接口/P2P 的槽位分配不重叠的索引，邻居变化时重算出口大小。
    public final LayerISidedInventory inventory = new LayerISidedInventory() {
        @Override
        public IPart getPart(ForgeDirection side) { return CableParts.this.getPart(side); }
    };

    public CableParts(MTEUniversalCable cable) {
        super((IPartHost) cable.getBaseMetaTileEntity());
        this.cable = cable;
    }

    @Override
    public AEColor getColor() { return cable.getGridColor(); }

    public ForgeDirection mount(ItemStack stack, ForgeDirection side, EntityPlayer player) {
        if (!getTile().getWorldObj().isRemote) addToWorld();
        return addPart(stack, side, player);
    }

    // 原生 P2P 调谐也会直接在容器内换件。NBT / 网络包读入时尚未入世，稍后统一连线。
    @Override
    public ForgeDirection addPart(ItemStack stack, ForgeDirection side, EntityPlayer player) {
        ForgeDirection placed = super.addPart(stack, side, player);
        if (placed != null && isInWorld() && !bridge(getPart(placed))) {
            removePart(placed, false);
            return null;
        }
        return placed;
    }

    @Override
    public void addToWorld() {
        if (isInWorld()) return;
        super.addToWorld();
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            IPart part = getPart(side);
            if (part != null) bridge(part);
        }
    }

    private boolean bridge(IPart part) {
        IGridNode node = part.getGridNode();
        if (node == null) return true; // 线缆锚等被动部件不需要网络节点
        IGridNode center = cable.getGridNode(ForgeDirection.UNKNOWN);
        for (var edge : node.getConnections()) {
            if (edge.getOtherSide(node) == center) return true;
        }
        try {
            AEApi.instance().createGridConnection(center, node);
            return true;
        } catch (FailedConnection e) {
            UniversalCableMod.LOG.warn("Cannot connect AE part at " + getLocation(), e);
            return false;
        }
    }

    public void updateLight() {
        int value = getLightValue();
        if (value == light) return;
        light = value;
        TileEntity te = getTile();
        te.getWorldObj().func_147451_t(te.xCoord, te.yCoord, te.zCoord);
    }
}
