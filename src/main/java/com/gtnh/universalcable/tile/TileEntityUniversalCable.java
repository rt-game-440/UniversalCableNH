package com.gtnh.universalcable.tile;

import java.util.EnumSet;
import java.util.List;

import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.ae2.UniversalChannelStats;
import com.gtnh.universalcable.block.BlockUniversalCable;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.IEnergyEndpoint;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.network.WorldEndpointAdapters;

import appeng.api.AEApi;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridNotification;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import gregtech.api.interfaces.tileentity.IEnergyConnected;

/**
 * 万用线缆 TileEntity：
 * <ul>
 *   <li>Zero-Tick（canUpdate() == false）：堆再多也不消耗每 tick 遍历开销</li>
 *   <li>同时实现 GT IEnergyConnected 与 AE2 IGridHost</li>
 *   <li>严格遵守 GT 剪线钳手动连接掩码（默认不自动乱连）</li>
 * </ul>
 */
public class TileEntityUniversalCable extends CablePartHost
    implements IEnergyConnected, IGridHost, IGridBlock, ICableNode, IUniversalChannelNode {

    private static final String TAG_CONNECTIONS = "uc_conn";
    private static final String TAG_COLOR = "uc_color";

    /**
     * 6 位连接掩码（bit 0..5 对应 ForgeDirection.VALID_DIRECTIONS）。
     */
    private byte connectionMask = 0;

    /**
     * GT 染色索引（-1 表示未染色，0..15 对应 GT 16 色）。
     */
    private byte colorization = -1;

    private UniversalEnergyNetwork energyNetwork;
    private IGridNode aeGridNode;
    private NBTTagCompound pendingGridData;
    private static final String TAG_GRID = "uc_grid";
    private boolean burnedOut = false;

    @Override
    public boolean canUpdate() {
        // Zero-Tick 极致优化：绝不进入世界 tickableTileEntities 列表
        return false;
    }

    @Override
    public CableTier getTier() {
        if (worldObj != null && getBlockType() instanceof BlockUniversalCable block) {
            return block.getTier();
        }
        return CableTier.IV;
    }

    @Override
    public CableSize getSize() {
        if (worldObj != null) {
            return CableSize.fromOrdinal(getBlockMetadata());
        }
        return CableSize.X1;
    }

    @Override
    public boolean isNodeValid() {
        return !burnedOut && !isInvalid() && worldObj != null;
    }

    /** 带部件的线缆使用相同的模型与碰撞几何。细线补接头，粗线在部件底座处收窄。 */
    public List<net.minecraft.util.AxisAlignedBB> bodyBoxes() {
        var boxes = new java.util.ArrayList<net.minecraft.util.AxisAlignedBB>(7);
        double radius = getSize().thickness / 2;
        double core = Math.min(radius, 3.0 / 16);
        boxes.add(net.minecraft.util.AxisAlignedBB.getBoundingBox(
            .5 - core, .5 - core, .5 - core, .5 + core, .5 + core, .5 + core));
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            var part = getPart(side);
            if (part == null && !isConnectedTo(side)) continue;
            double end = part == null ? .5 : .5 - Math.min(5, part.cableConnectionRenderTo()) / 16.0;
            if (end <= core) continue;
            double width = part == null ? radius : Math.min(core, .125);
            double middle = (end + core) / 2;
            double length = (end - core) / 2;
            double x = .5 + side.offsetX * middle;
            double y = .5 + side.offsetY * middle;
            double z = .5 + side.offsetZ * middle;
            double dx = side.offsetX == 0 ? width : length;
            double dy = side.offsetY == 0 ? width : length;
            double dz = side.offsetZ == 0 ? width : length;
            boxes.add(net.minecraft.util.AxisAlignedBB.getBoundingBox(x - dx, y - dy, z - dz, x + dx, y + dy, z + dz));
        }
        return boxes;
    }

    public byte getConnectionMask() {
        return connectionMask;
    }

    public boolean isConnectedTo(ForgeDirection side) {
        if (side == null || side == ForgeDirection.UNKNOWN) return false;
        return (connectionMask & (1 << side.ordinal())) != 0;
    }

    public void setConnected(ForgeDirection side, boolean connected) {
        if (side == null || side == ForgeDirection.UNKNOWN) return;
        if (connected && !canOpen(side)) return;
        byte oldMask = connectionMask;
        if (connected) {
            connectionMask |= (byte) (1 << side.ordinal());
        } else {
            connectionMask &= (byte) ~(1 << side.ordinal());
        }
        if (oldMask != connectionMask) {
            markDirty();
            if (worldObj != null) {
                worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
                if (!worldObj.isRemote) {
                    refreshGridNodeState();
                    if (energyNetwork != null) {
                        energyNetwork.markEndpointsDirty();
                    }
                }
            }
        }
    }

    public boolean toggleConnection(ForgeDirection side) {
        boolean next = !isConnectedTo(side);
        if (next && !canOpen(side)) return false;
        setConnected(side, next);
        if (worldObj != null && !worldObj.isRemote) {
            TileEntity neighbor = worldObj
                .getTileEntity(xCoord + side.offsetX, yCoord + side.offsetY, zCoord + side.offsetZ);
            if (neighbor instanceof TileEntityUniversalCable other && isColorCompatible(other)) {
                other.setConnected(side.getOpposite(), next);
            }
            // 立即重建连通网络，确保不同电压混接瞬间触发过压烧毁
            CableNetworkManager.INSTANCE.rebuildImmediate(this);
            if (!next && neighbor instanceof TileEntityUniversalCable other && !other.isInvalid()) {
                CableNetworkManager.INSTANCE.rebuildImmediate(other);
            }
        }
        return next;
    }

    public boolean isColorCompatible(TileEntityUniversalCable other) {
        if (other == null) return false;
        return this.colorization < 0 || other.colorization < 0 || this.colorization == other.colorization;
    }

    public UniversalEnergyNetwork getOrCreateEnergyNetwork() {
        if (energyNetwork == null && worldObj != null && !worldObj.isRemote) {
            CableNetworkManager.INSTANCE.rebuildImmediate(this);
        }
        return energyNetwork;
    }

    public UniversalEnergyNetwork getEnergyNetwork() {
        return energyNetwork;
    }

    public void setEnergyNetwork(UniversalEnergyNetwork network) {
        this.energyNetwork = network;
    }

    public int getHostedAEDeviceCount() {
        return UniversalChannelStats.getDeviceCount(getUniversalChannelGroupKey());
    }

    @Override
    public Object getUniversalChannelGroupKey() {
        return energyNetwork != null ? energyNetwork : this;
    }

    @Override
    public void validate() {
        super.validate();
        if (worldObj != null && !worldObj.isRemote) {
            // 延迟到下一 tick 启动初始化 AE2 节点和拓扑，避免区块加载期间跨区块递归死锁
            CableNetworkManager.INSTANCE.scheduleTopologyRebuild(this);
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        destroyAEGridNode();
        notifyNeighborsToRebuild();
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        if (aeGridNode != null) {
            pendingGridData = new NBTTagCompound();
            aeGridNode.saveToNBT(TAG_GRID, pendingGridData);
        }
        destroyAEGridNode();
        notifyNeighborsToRebuild();
    }

    private void notifyNeighborsToRebuild() {
        if (worldObj == null || worldObj.isRemote) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (!isConnectedTo(side)) continue;
            int nx = xCoord + side.offsetX;
            int ny = yCoord + side.offsetY;
            int nz = zCoord + side.offsetZ;
            if (worldObj.blockExists(nx, ny, nz)) {
                TileEntity neighbor = worldObj.getTileEntity(nx, ny, nz);
                if (neighbor instanceof TileEntityUniversalCable other && !other.isInvalid()) {
                    CableNetworkManager.INSTANCE.scheduleTopologyRebuild(other);
                }
            }
        }
    }

    public void onNeighborTileChanged() {
        if (worldObj == null || worldObj.isRemote) return;
        if (energyNetwork != null) {
            energyNetwork.markEndpointsDirty();
        }
        if (isInWorld()) parts().onNeighborChanged();
        refreshGridNodeState();
    }

    // ==================== ICableNode ====================

    @Override
    public void collectEndpoints(List<IEnergyEndpoint> out) {
        if (worldObj == null || worldObj.isRemote) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (!isConnectedTo(side)) continue;
            int nx = xCoord + side.offsetX;
            int ny = yCoord + side.offsetY;
            int nz = zCoord + side.offsetZ;
            if (!worldObj.blockExists(nx, ny, nz)) continue;
            TileEntity neighbor = worldObj.getTileEntity(nx, ny, nz);
            IEnergyEndpoint ep = WorldEndpointAdapters.create(this, neighbor, side.getOpposite());
            if (ep != null) {
                out.add(ep);
            }
        }
    }

    @Override
    public void onBurnout(BurnoutReason reason) {
        if (burnedOut || worldObj == null || worldObj.isRemote) return;
        burnedOut = true;
        destroyAEGridNode();
        if (UniversalConfig.enableBurnoutFireEffect) {
            worldObj.playSoundEffect(
                xCoord + 0.5,
                yCoord + 0.5,
                zCoord + 0.5,
                "random.fizz",
                0.7F,
                2.0F + worldObj.rand.nextFloat() * 0.4F);
            worldObj.setBlock(xCoord, yCoord, zCoord, Blocks.fire);
        } else {
            worldObj.setBlockToAir(xCoord, yCoord, zCoord);
        }
    }

    // ==================== GT IEnergyConnected & IColoredTileEntity ====================

    @Override
    public long injectEnergyUnits(ForgeDirection side, long aVoltage, long aAmperage) {
        if (burnedOut || worldObj == null || worldObj.isRemote) return 0L;
        if (side != ForgeDirection.UNKNOWN && !isConnectedTo(side)) return 0L;

        UniversalEnergyNetwork net = getOrCreateEnergyNetwork();
        if (net == null) return 0L;

        Object sourceIdentity = null;
        if (side != ForgeDirection.UNKNOWN) {
            sourceIdentity = worldObj.getTileEntity(xCoord + side.offsetX, yCoord + side.offsetY, zCoord + side.offsetZ);
        }

        long used = net.injectEnergy(aVoltage, aAmperage, sourceIdentity);
        if (used > 0L || net.getTransferredEUThisTick() > 0L) {
            CableNetworkManager.INSTANCE.markActiveThisTick(net);
        }
        return used;
    }

    @Override
    public boolean inputEnergyFrom(ForgeDirection side) {
        return !burnedOut && (side == ForgeDirection.UNKNOWN || isConnectedTo(side));
    }

    @Override
    public boolean outputsEnergyTo(ForgeDirection side) {
        return !burnedOut && (side == ForgeDirection.UNKNOWN || isConnectedTo(side));
    }

    @Override
    public byte getColorization() {
        return colorization;
    }

    @Override
    public byte setColorization(byte aColor) {
        if (aColor > 15 || aColor < -1) {
            aColor = -1;
        }
        if (this.colorization != aColor) {
            this.colorization = aColor;
            markDirty();
            if (worldObj != null) {
                worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
                if (!worldObj.isRemote) {
                    CableNetworkManager.INSTANCE.rebuildImmediate(this);
                }
            }
        }
        return this.colorization;
    }

    // ==================== AE2 IGridHost & IGridBlock ====================

    public void setPlacer(net.minecraft.entity.player.EntityPlayer player) {
        ensureAEGridNode();
        if (aeGridNode != null) aeGridNode.setPlayerID(AEApi.instance().registries().players().getID(player));
    }

    private void ensureAEGridNode() {
        if (aeGridNode == null && worldObj != null && !worldObj.isRemote && !burnedOut) {
            aeGridNode = AEApi.instance().createGridNode(this);
            if (pendingGridData != null && pendingGridData.hasKey(TAG_GRID)) {
                aeGridNode.loadFromNBT(TAG_GRID, pendingGridData);
            }
            pendingGridData = null;
            aeGridNode.updateState();
        }
    }

    private void refreshGridNodeState() {
        if (worldObj == null || worldObj.isRemote || burnedOut) return;
        if (aeGridNode == null) {
            ensureAEGridNode();
        } else {
            // 主动清理已通过剪线钳断开的旧 AE2 连接，避免 updateState 只增不删
            java.util.List<appeng.api.networking.IGridConnection> toDestroy = new java.util.ArrayList<>();
            for (appeng.api.networking.IGridConnection conn : aeGridNode.getConnections()) {
                ForgeDirection dir = conn.getDirection(aeGridNode);
                if (dir != ForgeDirection.UNKNOWN && !isConnectedTo(dir)) {
                    toDestroy.add(conn);
                }
            }
            for (appeng.api.networking.IGridConnection conn : toDestroy) {
                conn.destroy();
            }
            aeGridNode.updateState();
        }
    }

    private void destroyAEGridNode() {
        stopParts();
        if (aeGridNode != null) {
            aeGridNode.destroy();
            aeGridNode = null;
        }
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        if (worldObj != null && !worldObj.isRemote && !burnedOut) {
            if (getPart(dir) != null) return getPart(dir).getExternalFacingNode();
            if (dir == ForgeDirection.UNKNOWN || isConnectedTo(dir)) {
                ensureAEGridNode();
                return aeGridNode;
            }
        }
        return null;
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        return isConnectedTo(dir) ? AECableType.DENSE : AECableType.NONE;
    }

    @Override
    public void securityBreak() {
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.func_147480_a(xCoord, yCoord, zCoord, true);
        }
    }

    @Override
    public double getIdlePowerUsage() {
        return 0.0;
    }

    @Override
    public EnumSet<GridFlags> getFlags() {
        return EnumSet.of(GridFlags.DENSE_CAPACITY);
    }

    @Override
    public boolean isWorldAccessible() {
        return true;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    @Override
    public AEColor getGridColor() {
        if (colorization >= 0 && colorization < AEColor.values().length - 1) {
            return AEColor.values()[colorization];
        }
        return AEColor.Transparent;
    }

    @Override
    public void onGridNotification(GridNotification notification) {}

    @Override
    public void setNetworkStatus(IGrid grid, int channelsInUse) {}

    @Override
    public EnumSet<ForgeDirection> getConnectableSides() {
        EnumSet<ForgeDirection> sides = EnumSet.noneOf(ForgeDirection.class);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (isConnectedTo(side)) {
                sides.add(side);
            }
        }
        return sides;
    }

    @Override
    public IGridHost getMachine() {
        return this;
    }

    @Override
    public void gridChanged() {}

    @Override
    public ItemStack getMachineRepresentation() {
        return new ItemStack(getBlockType(), 1, getBlockMetadata());
    }

    // ==================== NBT & Sync ====================

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (tag.hasKey(TAG_GRID)) {
            pendingGridData = new NBTTagCompound();
            pendingGridData.setTag(TAG_GRID, tag.getCompoundTag(TAG_GRID));
        }
        connectionMask = tag.getByte(TAG_CONNECTIONS);
        colorization = tag.hasKey(TAG_COLOR) ? tag.getByte(TAG_COLOR) : -1;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (aeGridNode != null) aeGridNode.saveToNBT(TAG_GRID, tag);
        else if (pendingGridData != null && pendingGridData.hasKey(TAG_GRID))
            tag.setTag(TAG_GRID, pendingGridData.getCompoundTag(TAG_GRID));
        tag.setByte(TAG_CONNECTIONS, connectionMask);
        tag.setByte(TAG_COLOR, colorization);
    }

    @Override
    public Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByte(TAG_CONNECTIONS, connectionMask);
        tag.setByte(TAG_COLOR, colorization);
        writeParts(tag);
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        NBTTagCompound tag = pkt.func_148857_g();
        readParts(tag);
        connectionMask = tag.getByte(TAG_CONNECTIONS);
        colorization = tag.hasKey(TAG_COLOR) ? tag.getByte(TAG_COLOR) : -1;
        if (worldObj != null) {
            worldObj.markBlockRangeForRenderUpdate(xCoord, yCoord, zCoord, xCoord, yCoord, zCoord);
        }
    }
}
