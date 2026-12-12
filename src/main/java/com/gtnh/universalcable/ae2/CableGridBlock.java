package com.gtnh.universalcable.ae2;

import java.util.EnumSet;

import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import appeng.api.networking.GridFlags;
import appeng.api.networking.GridNotification;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;

/**
 * 稳定的 AE2 {@link IGridBlock} 代理句柄：
 * <ul>
 * <li>AE2 {@code GridNode} 在构造时固化了对 {@code IGridBlock} 的 final 引用；</li>
 * <li>原地热升级万用线缆时，通过 {@link #rebind(MTEUniversalCable)} 将代理切换至新等级线缆实例，
 * 从而完整保留 {@code IGridNode} 及其全部连接，实现零中断热替换；</li>
 * <li>同时实现 {@link IUniversalChannelNode}，确保 AE2 单频道寻路 Mixin 持续生效。</li>
 * </ul>
 */
public final class CableGridBlock implements IGridBlock, IUniversalChannelNode {

    private MTEUniversalCable cable;

    public CableGridBlock(MTEUniversalCable cable) {
        this.cable = cable;
    }

    public void rebind(MTEUniversalCable newCable) {
        this.cable = newCable;
    }

    public MTEUniversalCable getCable() {
        return cable;
    }

    @Override
    public Object getUniversalChannelGroupKey() {
        return cable.getUniversalChannelGroupKey();
    }

    @Override
    public double getIdlePowerUsage() {
        return cable.getIdlePowerUsage();
    }

    @Override
    public EnumSet<GridFlags> getFlags() {
        return cable.getFlags();
    }

    @Override
    public boolean hasFlag(GridFlags flag) {
        return cable.hasFlag(flag);
    }

    @Override
    public boolean isWorldAccessible() {
        return cable.isWorldAccessible();
    }

    @Override
    public DimensionalCoord getLocation() {
        return cable.getLocation();
    }

    @Override
    public AEColor getGridColor() {
        return cable.getGridColor();
    }

    @Override
    public void onGridNotification(GridNotification notification) {
        cable.onGridNotification(notification);
    }

    @Override
    public void setNetworkStatus(IGrid grid, int channelsInUse) {
        cable.setNetworkStatus(grid, channelsInUse);
    }

    @Override
    public EnumSet<ForgeDirection> getConnectableSides() {
        return cable.getConnectableSides();
    }

    @Override
    public IGridHost getMachine() {
        return cable.getMachine();
    }

    @Override
    public void gridChanged() {
        cable.gridChanged();
    }

    @Override
    public ItemStack getMachineRepresentation() {
        return cable.getMachineRepresentation();
    }
}
