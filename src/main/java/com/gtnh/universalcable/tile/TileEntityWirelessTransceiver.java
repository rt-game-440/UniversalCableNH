package com.gtnh.universalcable.tile;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.api.IGuiHolder;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.value.sync.SyncHandlers;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.ae2.UniversalChannelStats;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.IEnergyEndpoint;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.network.WorldEndpointAdapters;
import com.gtnh.universalcable.wireless.WirelessChannelInfo;
import com.gtnh.universalcable.wireless.WirelessNetworkManager;
import com.gtnh.universalcable.wireless.WirelessNetworkStorage;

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
 * 无线万用收发器 TileEntity：
 * <ul>
 *   <li>Zero-Tick（canUpdate() == false）</li>
 *   <li>跨维度共享 GTEU 自适应电网 + AE2 单频道星型网络</li>
 *   <li>内置 ModularUI2 易管理界面：创建/切换频道名、查看实时吞吐与在线节点数</li>
 * </ul>
 */
public class TileEntityWirelessTransceiver extends TileEntity
    implements IEnergyConnected, IGridHost, IGridBlock, ICableNode, IUniversalChannelNode, IGuiHolder<PosGuiData> {

    private static final String TAG_CHANNEL_ID = "uc_ch_id";
    private static final String TAG_CHANNEL_NAME = "uc_ch_name";
    private static final String TAG_OWNER = "uc_owner";
    private static final String TAG_PUBLIC = "uc_public";

    private UUID channelId;
    private String channelName = "";
    private UUID ownerUuid;
    private boolean createAsPublic = false;

    private IGridNode aeGridNode;
    private boolean burnedOut = false;

    @Override
    public boolean canUpdate() {
        return false;
    }

    @Override
    public CableTier getTier() {
        if (worldObj != null) {
            return CableTier.fromOrdinal(getBlockMetadata());
        }
        return CableTier.IV;
    }

    @Override
    public boolean isNodeValid() {
        return !burnedOut && !isInvalid() && worldObj != null;
    }

    public UUID getChannelId() {
        return channelId;
    }

    public String getChannelName() {
        return channelName != null ? channelName : "";
    }

    public void setOwner(EntityPlayer player) {
        if (player != null) {
            this.ownerUuid = player.getUniqueID();
            markDirty();
        }
    }

    public void bindToChannel(UUID newChannelId, String newChannelName) {
        if (worldObj != null && !worldObj.isRemote) {
            if (this.channelId != null) {
                WirelessNetworkManager.INSTANCE.unregisterNode(this.channelId, this);
                if (!this.channelId.equals(newChannelId)) {
                    WirelessNetworkStorage.get()
                        .removeNode(this.channelId, worldObj.provider.dimensionId, xCoord, yCoord, zCoord);
                }
            }
        }
        this.channelId = newChannelId;
        this.channelName = newChannelName != null ? newChannelName : "";
        markDirty();
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
            if (!worldObj.isRemote && this.channelId != null) {
                WirelessNetworkStorage.get()
                    .recordNode(this.channelId, worldObj.provider.dimensionId, xCoord, yCoord, zCoord, getTier());
                ensureAEGridNode();
                WirelessNetworkManager.INSTANCE.registerNode(this.channelId, this);
            }
        }
    }

    /**
     * 区块加载入世时检查是否在该节点未加载期间发生过整组频道升级；
     * 若命中待升级目标等级则先原地切换 metadata，再登记到存储。
     */
    public void applyPendingUpgradeIfNeeded() {
        if (worldObj == null || worldObj.isRemote || channelId == null || burnedOut) return;
        int dim = worldObj.provider.dimensionId;
        WirelessNetworkStorage storage = WirelessNetworkStorage.get();
        CableTier pending = storage.consumePendingUpgrade(channelId, dim, xCoord, yCoord, zCoord);
        if (pending != null && getTier() != pending) {
            hotSwapTier(pending);
        } else {
            storage.recordNode(channelId, dim, xCoord, yCoord, zCoord, getTier());
        }
    }

    /** 原地零中断变更收发器等级（修改方块 metadata，保留 TileEntity 与 AE2 节点及星型连接）。 */
    public void hotSwapTier(CableTier targetTier) {
        if (worldObj == null || worldObj.isRemote || targetTier == null || burnedOut) return;
        int targetMeta = targetTier.ordinal();
        if (getBlockMetadata() != targetMeta) {
            worldObj.setBlockMetadataWithNotify(xCoord, yCoord, zCoord, targetMeta, 3);
        }
        markDirty();
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    public void bindOrCreateByName(String name, EntityPlayer player) {
        if (worldObj == null || worldObj.isRemote) return;
        UUID pid = player != null ? player.getUniqueID() : ownerUuid;
        String pname = player != null ? player.getCommandSenderName() : "Unknown";
        WirelessChannelInfo info = WirelessNetworkStorage.get()
            .findOrCreateByName(name, pid, pname, createAsPublic, getTier());
        bindToChannel(info.id, info.name);
    }

    public UniversalEnergyNetwork getWirelessEnergyNetwork() {
        return channelId != null ? WirelessNetworkManager.INSTANCE.getEnergyNetwork(channelId) : null;
    }

    public int getHostedAEDeviceCount() {
        return UniversalChannelStats.getDeviceCount(getUniversalChannelGroupKey());
    }

    @Override
    public Object getUniversalChannelGroupKey() {
        return channelId != null ? channelId : this;
    }

    public IGridNode getInternalGridNode() {
        ensureAEGridNode();
        return aeGridNode;
    }

    @Override
    public void validate() {
        super.validate();
        if (worldObj != null && !worldObj.isRemote) {
            WirelessNetworkManager.INSTANCE.scheduleInit(this);
        }
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (worldObj != null && !worldObj.isRemote && channelId != null) {
            WirelessNetworkManager.INSTANCE.unregisterNode(channelId, this);
        }
        destroyAEGridNode();
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        if (worldObj != null && !worldObj.isRemote && channelId != null) {
            WirelessNetworkManager.INSTANCE.unregisterNode(channelId, this);
        }
        destroyAEGridNode();
    }

    public void onNeighborTileChanged() {
        if (worldObj != null && !worldObj.isRemote && channelId != null) {
            WirelessNetworkManager.INSTANCE.markEndpointsDirty(channelId);
        }
    }

    // ==================== ModularUI2 管理界面 ====================

    @Override
    public ModularPanel buildUI(PosGuiData data, PanelSyncManager syncManager, UISettings settings) {
        ModularPanel panel = ModularPanel.defaultPanel("wireless_universal_panel", 200, 150);
        if (com.gtnh.universalcable.test.FieldTestRunner.AUTO_TEST_ENABLED && worldObj.isRemote) {
            com.gtnh.universalcable.test.FieldTestRunner.wirelessPanel = panel;
        }

        StringSyncValue channelNameSync = SyncHandlers
            .string(this::getChannelName, val -> bindOrCreateByName(val, data.getPlayer()))
            .allowC2S();
        syncManager.syncValue("channelName", channelNameSync);

        var throughputSync = SyncHandlers.longNumber(() -> {
            UniversalEnergyNetwork net = getWirelessEnergyNetwork();
            return net != null ? net.getLastTickTransferredEU() : 0L;
        }, ignored -> {});
        syncManager.syncValue("throughput", throughputSync);

        var onlineNodesSync = SyncHandlers.intNumber(
            () -> channelId != null ? WirelessNetworkManager.INSTANCE.getOnlineNodeCount(channelId) : 0,
            ignored -> {});
        syncManager.syncValue("onlineNodes", onlineNodesSync);

        var aeDevicesSync = SyncHandlers.intNumber(this::getHostedAEDeviceCount, ignored -> {});
        syncManager.syncValue("aeDevices", aeDevicesSync);

        var publicSync = SyncHandlers.bool(() -> createAsPublic, val -> {
            createAsPublic = val;
            markDirty();
        }).allowC2S();
        syncManager.syncValue("isPublic", publicSync);

        // 标题
        panel.child(
            new TextWidget<>(
                IKey.lang("gui.gtnhuniversalcable.title", getTier().tierName)).pos(8, 8));

        // 频道名输入框（回车即绑定或新建）
        panel.child(new TextWidget<>(IKey.lang("gui.gtnhuniversalcable.channel")).pos(8, 24));
        panel.child(
            new TextFieldWidget().value(channelNameSync)
                .pos(8, 36)
                .size(184, 18));

        // 切换公私有
        panel.child(
            new ButtonWidget<>().name("channelVisibility").pos(8, 60)
                .size(88, 18)
                .overlay(IKey.lang(() -> publicSync.getBoolValue() ? "gui.gtnhuniversalcable.public" : "gui.gtnhuniversalcable.private"))
                .onMousePressed(mouseButton -> {
                    publicSync.setBoolValue(!publicSync.getBoolValue());
                    return true;
                }));

        panel.child(new TextWidget<>(IKey.lang("tooltip.gtnhuniversalcable.amperage")).pos(102, 65));
        panel.child(new TextWidget<>(IKey.dynamic(() -> String.format("%,d EU/t", throughputSync.getLongValue())))
            .pos(8, 86));

        panel.child(
            new TextWidget<>(
                IKey.lang("waila.gtnhuniversalcable.wireless_nodes", () -> new Object[] { onlineNodesSync.getIntValue() })).pos(8, 102));

        panel.child(
            new TextWidget<>(
                IKey.lang("waila.gtnhuniversalcable.ae_status", () -> new Object[] { aeDevicesSync.getIntValue() })).pos(8, 118));

        panel.child(new TextWidget<>(IKey.lang("gui.gtnhuniversalcable.hint")).pos(8, 134));

        return panel;
    }

    // ==================== ICableNode ====================

    @Override
    public void collectEndpoints(List<IEnergyEndpoint> out) {
        if (worldObj == null || worldObj.isRemote) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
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
        if (channelId != null) {
            WirelessNetworkManager.INSTANCE.unregisterNode(channelId, this);
            WirelessNetworkStorage.get().removeNode(channelId, worldObj.provider.dimensionId, xCoord, yCoord, zCoord);
        }
        destroyAEGridNode();
        if (UniversalConfig.enableBurnoutFireEffect) {
            worldObj.playSoundEffect(xCoord + 0.5, yCoord + 0.5, zCoord + 0.5, "random.fizz", 0.8F, 1.8F);
            worldObj.setBlock(xCoord, yCoord, zCoord, Blocks.fire);
        } else {
            worldObj.setBlockToAir(xCoord, yCoord, zCoord);
        }
    }

    // ==================== GT IEnergyConnected ====================

    @Override
    public long injectEnergyUnits(ForgeDirection side, long aVoltage, long aAmperage) {
        if (burnedOut || worldObj == null || worldObj.isRemote || channelId == null) return 0L;
        UniversalEnergyNetwork net = getWirelessEnergyNetwork();
        if (net == null) return 0L;

        Object sourceIdentity = side != ForgeDirection.UNKNOWN
            ? worldObj.getTileEntity(xCoord + side.offsetX, yCoord + side.offsetY, zCoord + side.offsetZ)
            : null;
        long used = net.injectEnergy(aVoltage, aAmperage, sourceIdentity);
        if (used > 0L || net.getTransferredEUThisTick() > 0L) {
            CableNetworkManager.INSTANCE.markActiveThisTick(net);
        }
        return used;
    }

    @Override
    public boolean inputEnergyFrom(ForgeDirection side) {
        return !burnedOut;
    }

    @Override
    public boolean outputsEnergyTo(ForgeDirection side) {
        return !burnedOut;
    }

    @Override
    public byte getColorization() {
        return -1;
    }

    @Override
    public byte setColorization(byte aColor) {
        return -1;
    }

    // ==================== AE2 IGridHost & IGridBlock ====================

    private void ensureAEGridNode() {
        if (aeGridNode == null && worldObj != null && !worldObj.isRemote && !burnedOut) {
            aeGridNode = AEApi.instance().createGridNode(this);
            aeGridNode.updateState();
        }
    }

    private void destroyAEGridNode() {
        if (aeGridNode != null) {
            aeGridNode.destroy();
            aeGridNode = null;
        }
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        if (worldObj != null && !worldObj.isRemote && !burnedOut) {
            ensureAEGridNode();
            return aeGridNode;
        }
        return null;
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        return AECableType.DENSE;
    }

    @Override
    public void securityBreak() {
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.func_147480_a(xCoord, yCoord, zCoord, true);
        }
    }

    @Override
    public double getIdlePowerUsage() {
        return UniversalConfig.wirelessIdlePowerAE;
    }

    @Override
    public EnumSet<GridFlags> getFlags() {
        return EnumSet.of(GridFlags.DENSE_CAPACITY);
    }

    /** AE2 寻路每个节点都要多次查询标志，避免每次分配新的 EnumSet。 */
    @Override
    public boolean hasFlag(GridFlags flag) {
        return flag == GridFlags.DENSE_CAPACITY;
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
        return AEColor.Transparent;
    }

    @Override
    public void onGridNotification(GridNotification notification) {}

    @Override
    public void setNetworkStatus(IGrid grid, int channelsInUse) {}

    @Override
    public EnumSet<ForgeDirection> getConnectableSides() {
        return EnumSet.allOf(ForgeDirection.class);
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
        channelId = tag.hasKey(TAG_CHANNEL_ID) ? UUID.fromString(tag.getString(TAG_CHANNEL_ID)) : null;
        channelName = tag.getString(TAG_CHANNEL_NAME);
        ownerUuid = tag.hasKey(TAG_OWNER) ? UUID.fromString(tag.getString(TAG_OWNER)) : null;
        createAsPublic = tag.getBoolean(TAG_PUBLIC);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (channelId != null) {
            tag.setString(TAG_CHANNEL_ID, channelId.toString());
        }
        tag.setString(TAG_CHANNEL_NAME, getChannelName());
        if (ownerUuid != null) {
            tag.setString(TAG_OWNER, ownerUuid.toString());
        }
        tag.setBoolean(TAG_PUBLIC, createAsPublic);
    }

    @Override
    public Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        writeToNBT(tag);
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity pkt) {
        readFromNBT(pkt.func_148857_g());
    }
}
