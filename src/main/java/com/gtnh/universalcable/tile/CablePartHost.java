package com.gtnh.universalcable.tile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.AEApi;
import appeng.api.exceptions.FailedConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.parts.*;
import appeng.api.util.AEColor;
import appeng.parts.CableBusContainer;
import appeng.parts.automation.PartExportBus;
import appeng.parts.automation.PartImportBus;
import appeng.parts.automation.PartLevelEmitter;
import appeng.parts.misc.PartStorageBus;
import appeng.parts.reporting.PartCraftingTerminal;
import appeng.parts.reporting.PartPatternTerminal;
import appeng.parts.reporting.PartTerminal;
import appeng.util.Platform;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import com.gtnh.universalcable.UniversalCableMod;

/** 中心由万用线缆占用，AE 容器仅管理侧面。 */
public abstract class CablePartHost extends TileEntity implements IPartHost, IGridHost {

    private static final String PARTS = "uc_parts";
    private CableBusContainer bus;

    public abstract boolean isConnectedTo(ForgeDirection side);
    public abstract AEColor getGridColor();

    public CableBusContainer parts() {
        return bus;
    }

    private CableBusContainer container() {
        if (bus == null) bus = new CableBusContainer(this);
        return bus;
    }

    public boolean canOpen(ForgeDirection side) {
        if (side == ForgeDirection.UNKNOWN || getPart(side) != null) return false;
        if (worldObj == null) return true;
        int x = xCoord + side.offsetX, y = yCoord + side.offsetY, z = zCoord + side.offsetZ;
        return !worldObj.blockExists(x, y, z)
            || !(worldObj.getTileEntity(x, y, z) instanceof CablePartHost other)
            || other.getPart(side.getOpposite()) == null;
    }

    @Override
    public boolean canAddPart(ItemStack stack, ForgeDirection side) {
        if (side == ForgeDirection.UNKNOWN || isBlocked(side) || getPart(side) != null
            || !(stack.getItem() instanceof IPartItem item)) return false;
        IPart part = item.createPartFromItemStack(stack.copy());
        if (part == null || !part.canBePlacedOn(BusSupport.CABLE)) return false;
        Class<?> type = part.getClass();
        return type == PartTerminal.class || type == PartCraftingTerminal.class || type == PartPatternTerminal.class
            || type == PartStorageBus.class || type == PartLevelEmitter.class
            || type == PartImportBus.class || type == PartExportBus.class;
    }

    public boolean canEdit(EntityPlayer player) {
        if (!Platform.hasPermissions(getLocation(), player)) return false;
        IGridNode node = getGridNode(ForgeDirection.UNKNOWN);
        if (node == null || node.getGrid() == null) return false;
        appeng.api.networking.security.ISecurityGrid security = node.getGrid()
            .getCache(appeng.api.networking.security.ISecurityGrid.class);
        return security.hasPermission(player, appeng.api.config.SecurityPermissions.BUILD);
    }

    @Override
    public ForgeDirection addPart(ItemStack stack, ForgeDirection side, EntityPlayer player) {
        if (!canAddPart(stack, side)) return null;
        if (!worldObj.isRemote && player != null && !canEdit(player)) return null;
        container();
        startParts();
        ForgeDirection placed = bus.addPart(stack, side, player);
        if (placed != null && !worldObj.isRemote && !bridge(side)) {
            removePart(side, false);
            return null;
        }
        return placed;
    }

    public void startParts() {
        if (bus == null || bus.isInWorld() || worldObj.isRemote || isInvalid()) return;
        bus.addToWorld();
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (getPart(side) != null && !bridge(side)) {
                UniversalCableMod.LOG.warn("Cannot reconnect AE part at {} {}", getLocation(), side);
            }
        }
    }

    // 部件节点随 removeFromWorld 销毁，重载时只为新节点建边。
    private boolean bridge(ForgeDirection side) {
        IGridNode center = getGridNode(ForgeDirection.UNKNOWN);
        IGridNode node = getPart(side).getGridNode();
        if (node == null || center == null) return false;
        for (var connection : node.getConnections()) {
            if (connection.getOtherSide(node) == center) return true;
        }
        try {
            AEApi.instance().createGridConnection(center, node);
            return true;
        } catch (FailedConnection e) {
            UniversalCableMod.LOG.warn("AE part connection failed at " + getLocation(), e);
            return false;
        }
    }

    protected void stopParts() {
        if (bus != null) bus.removeFromWorld();
    }

    public void dropParts() {
        if (bus == null || worldObj.isRemote) return;
        var drops = bus.getDrops(new ArrayList<>());
        clearContainer();
        Platform.spawnDrops(worldObj, xCoord, yCoord, zCoord, drops);
    }

    @Override
    public void clearContainer() {
        stopParts();
        bus = null;
    }

    @Override
    public void removePart(ForgeDirection side, boolean suppressUpdate) {
        if (bus == null) return;
        bus.removePart(side, suppressUpdate);
        if (!suppressUpdate) cleanup();
    }

    @Override
    public void cleanup() {
        if (bus != null && bus.isEmpty()) clearContainer();
    }

    @Override
    public boolean isEmpty() {
        return false; // 最后一个侧部件拆除后中心线缆仍存在
    }

    @Override
    public boolean isBlocked(ForgeDirection side) {
        return isConnectedTo(side);
    }

    @Override
    public IPart getPart(ForgeDirection side) {
        return bus == null ? null : bus.getPart(side);
    }

    @Override
    public SelectedPart selectPart(Vec3 hit) {
        return bus == null ? new SelectedPart() : bus.selectPart(hit);
    }

    @Override
    public IFacadeContainer getFacadeContainer() {
        return container().getFacadeContainer();
    }

    @Override
    public Set<LayerFlags> getLayerFlags() {
        return bus == null ? Collections.emptySet() : bus.getLayerFlags();
    }

    @Override
    public TileEntity getTile() {
        return this;
    }

    @Override
    public AEColor getColor() {
        return getGridColor();
    }

    @Override
    public boolean hasRedstone(ForgeDirection side) {
        return bus != null && bus.hasRedstone(side);
    }

    @Override
    public boolean isInWorld() {
        return bus != null && bus.isInWorld();
    }

    @Override
    public void markForSave() {
        if (worldObj != null && !worldObj.isRemote) markDirty();
    }

    @Override
    public void markForUpdate() {
        if (worldObj != null) worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    @Override
    public void partChanged() {
        notifyNeighbors();
    }

    @Override
    public void notifyNeighbors() {
        if (worldObj != null && !worldObj.isRemote && isInWorld() && !CableBusContainer.isLoading()) {
            Platform.notifyBlocksOfNeighbors(worldObj, xCoord, yCoord, zCoord);
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (bus == null || bus.isEmpty()) return;
        NBTTagCompound data = new NBTTagCompound();
        bus.writeToNBT(data);
        tag.setTag(PARTS, data);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        clearContainer();
        if (tag.hasKey(PARTS)) container().readFromNBT(tag.getCompoundTag(PARTS));
    }

    protected void writeParts(NBTTagCompound tag) {
        if (bus == null || bus.isEmpty()) return;
        ByteBuf buffer = Unpooled.buffer();
        try {
            bus.writeToStream(buffer);
            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            tag.setByteArray(PARTS, data);
        } catch (IOException e) {
            UniversalCableMod.LOG.error("AE part sync failed", e);
        } finally {
            buffer.release();
        }
    }

    protected void readParts(NBTTagCompound tag) {
        if (!tag.hasKey(PARTS)) {
            clearContainer();
            return;
        }
        ByteBuf buffer = Unpooled.wrappedBuffer(tag.getByteArray(PARTS));
        try {
            container().readFromStream(buffer);
        } catch (IOException e) {
            UniversalCableMod.LOG.error("AE part decode failed", e);
        } finally {
            buffer.release();
        }
    }
}
