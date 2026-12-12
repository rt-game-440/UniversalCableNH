package com.gtnh.universalcable.ae2;

import java.util.Collections;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import appeng.api.implementations.tiles.ITileStorageMonitorable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.parts.IFacadeContainer;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.LayerFlags;
import appeng.api.parts.SelectedPart;
import appeng.api.storage.IStorageMonitorable;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.parts.CableBusContainer;
import appeng.util.Platform;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** AE 的 GUI 和交互包按坐标查找 IPartHost，宿主必须是真实的 GT 方块实体。 */
public interface CablePartHost extends IPartHost, ITileStorageMonitorable {

    @Override
    default IStorageMonitorable getMonitorable(ForgeDirection side, BaseActionSource source) {
        return getPart(side) instanceof ITileStorageMonitorable port ? port.getMonitorable(side, source) : null;
    }

    default MTEUniversalCable uc$cable() {
        return ((IGregTechTileEntity) this).getMetaTileEntity() instanceof MTEUniversalCable cable ? cable : null;
    }

    default CableParts uc$parts() {
        MTEUniversalCable cable = uc$cable();
        return cable == null ? null : cable.parts();
    }

    @Override
    default boolean canAddPart(ItemStack stack, ForgeDirection side) {
        return uc$cable() != null && uc$cable().canMount(stack, side);
    }

    @Override
    default ForgeDirection addPart(ItemStack stack, ForgeDirection side, EntityPlayer player) {
        if (!canAddPart(stack, side) || player == null) return null;
        MTEUniversalCable cable = uc$cable();
        if (!getTile().getWorldObj().isRemote && !cable.canEdit(player)) return null;
        return cable.ensureParts().mount(stack, side, player);
    }

    @Override
    default void removePart(ForgeDirection side, boolean suppressUpdate) {
        if (uc$parts() != null) uc$parts().removePart(side, suppressUpdate);
    }

    @Override
    default IPart getPart(ForgeDirection side) {
        return side == null || uc$parts() == null ? null : uc$parts().getPart(side);
    }

    @Override
    default boolean isBlocked(ForgeDirection side) {
        return uc$cable() == null || !uc$cable().freeFace(side);
    }

    @Override
    default DimensionalCoord getLocation() { return new DimensionalCoord(getTile()); }

    // 中心始终有 GT 线缆；拆掉最后一个部件不能让 AE 删除整个方块。
    @Override
    default boolean isEmpty() { return false; }

    @Override
    default void cleanup() {}

    @Override
    default void clearContainer() { if (uc$cable() != null) uc$cable().clearParts(); }

    @Override
    default SelectedPart selectPart(Vec3 hit) {
        return uc$parts() == null ? new SelectedPart() : uc$parts().selectPart(hit);
    }

    @Override
    default IFacadeContainer getFacadeContainer() {
        return (uc$cable() == null ? new CableBusContainer(this) : uc$cable().ensureParts()).getFacadeContainer();
    }

    @Override
    default Set<LayerFlags> getLayerFlags() {
        return uc$parts() == null ? Collections.emptySet() : uc$parts().getLayerFlags();
    }

    @Override
    default TileEntity getTile() {
        return (TileEntity) this;
    }

    @Override
    default AEColor getColor() {
        return uc$cable() == null ? AEColor.Transparent : uc$cable().getGridColor();
    }

    @Override
    default boolean hasRedstone(ForgeDirection side) {
        return uc$parts() != null && uc$parts().hasRedstone(side);
    }

    @Override
    default boolean isInWorld() {
        return uc$parts() != null && uc$parts().isInWorld();
    }

    @Override
    default void markForSave() {
        if (getTile().getWorldObj() != null && !getTile().getWorldObj().isRemote) getTile().markDirty();
    }

    @Override
    default void markForUpdate() {
        if (getTile().getWorldObj() != null) {
            if (!getTile().getWorldObj().isRemote) ((IGregTechTileEntity) this).issueTileUpdate();
            if (uc$parts() != null) uc$parts().updateLight();
        }
    }

    @Override
    default void partChanged() {
        notifyNeighbors();
    }

    @Override
    default void notifyNeighbors() {
        if (!isInWorld()) return;
        uc$parts().inventory.notifyNeighbors();
        if (!CableBusContainer.isLoading()) {
            Platform.notifyBlocksOfNeighbors(getTile().getWorldObj(), getTile().xCoord, getTile().yCoord, getTile().zCoord);
        }
    }
}
