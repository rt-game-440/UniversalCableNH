package com.gtnh.universalcable.cable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.ae2.UniversalChannelStats;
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
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import gregtech.api.enums.Dyes;
import gregtech.api.enums.MaterialIconRegistry;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTECable;
import gregtech.api.render.TextureFactory;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

/**
 * 万用线缆：本体就是一根 GT {@link MTECable}（超导、零损耗、绝缘），由 GT 原生负责放置、剪线钳、连接、染色、覆盖板、WAILA。
 * 在此基础上扩展三件事：
 * <ul>
 * <li>传电改走 {@link UniversalEnergyNetwork}：按每台机器的安全电压自适应降压，送入普通 GT 线缆时降到其额定电压；</li>
 * <li>0 tick：初始化完成后用 GT 原生 tryDisableTicking 移出 tick 列表，连接/邻居/覆盖板/染色变化时临时唤醒；</li>
 * <li>额外持有一个 AE2 GridNode，同一套 GT 连接面同时承载 ME 网络，整条线缆只占上游 1 个频道。</li>
 * </ul>
 * AE2 通过 Mixin 让 GT 的 BaseMetaPipeEntity 实现 {@link IGridHost}，再转交给本类。
 */
public class MTEUniversalCable extends MTECable implements IGridBlock, IUniversalChannelNode, ICableNode {

    private static final String TAG_GRID = "uc_grid";
    private static final String TAG_OWNER = "uc_owner";

    public final CableTier tier;
    public final CableSize size;
    private final short[] tierRGBa;

    private IGridNode gridNode;
    private NBTTagCompound pendingGridData;
    private int ownerId = -1;
    private Group group;

    private UniversalEnergyNetwork energyNetwork;
    private boolean burnedOut;
    /** 唤醒后至少保持 tick 到该计时值，保证 GT 完成连接同步。 */
    private long awakeUntil;

    /** 注册用构造（占用 GT MetaTileEntity ID）。 */
    public MTEUniversalCable(int id, CableTier tier, CableSize size) {
        super(
            id,
            "universalcable." + tier.tierName.toLowerCase() + "." + size.suffix,
            null,
            size.thickness,
            superconductor(tier),
            0L,
            size.amperage,
            tier.maxVoltage,
            true,
            false);
        this.tier = tier;
        this.size = size;
        this.tierRGBa = rgba(tier.colorRgb);
    }

    /** 世界内实例构造（由 {@link #newMetaEntity} 调用）。 */
    protected MTEUniversalCable(String name, CableTier tier, CableSize size) {
        super(name, size.thickness, superconductor(tier), 0L, size.amperage, tier.maxVoltage, true, false);
        this.tier = tier;
        this.size = size;
        this.tierRGBa = rgba(tier.colorRgb);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity baseTile) {
        return new MTEUniversalCable(mName, tier, size);
    }

    static Materials superconductor(CableTier tier) {
        return switch (tier) {
            case IV -> Materials.SuperconductorIV;
            case LuV -> Materials.SuperconductorLuV;
            case ZPM -> Materials.SuperconductorZPM;
            case UV -> Materials.SuperconductorUV;
            case UHV -> Materials.SuperconductorUHV;
            case UEV -> Materials.SuperconductorUEV;
            case UIV -> Materials.SuperconductorUIV;
            case UMV -> Materials.SuperconductorUMV;
        };
    }

    private static short[] rgba(int rgb) {
        return new short[] { (short) (rgb >> 16 & 0xFF), (short) (rgb >> 8 & 0xFF), (short) (rgb & 0xFF), 0 };
    }

    // ==================== 名称、描述、外观 ====================

    @Override
    public String getLocalizedName() {
        // GT 客户端在父类构造期间就会读取描述，此时子类字段尚未赋值
        if (tier == null || size == null) return mName;
        return StatCollector.translateToLocalFormatted("gtnhuniversalcable.cable.name", tier.tierName, size.suffix);
    }

    @Override
    public boolean shouldSkipMaterialTooltip() {
        return true;
    }

    @Override
    public String[] getDescription() {
        String[] base = super.getDescription();
        String[] out = new String[base.length + 2];
        System.arraycopy(base, 0, out, 0, base.length);
        out[base.length] = StatCollector.translateToLocal("gtnhuniversalcable.cable.desc.me");
        out[base.length + 1] = StatCollector.translateToLocal("gtnhuniversalcable.cable.desc.channel");
        return out;
    }

    /** 与 GT 绝缘线缆相同的结构：两端露出超导芯，绝缘层未染色时用电压等级色区分。 */
    @Override
    public ITexture[] getTexture(IGregTechTileEntity base, ForgeDirection side, int facing, int colorIndex,
        boolean connected, boolean redstone) {
        short[] insulation = Dyes.getModulation(colorIndex, tierRGBa);
        if (!connected) return new ITexture[] { TextureFactory.of(Textures.BlockIcons.INSULATION_FULL, insulation) };
        return new ITexture[] {
            TextureFactory.of(mMaterial.mIconSet.mTextures[MaterialIconRegistry.IconType.WIRE.ordinal()], mMaterial.mRGBa),
            TextureFactory.of(insulationRing(getThickness()), insulation) };
    }

    private static IIconContainer insulationRing(float thickness) {
        if (thickness < 0.374F) return Textures.BlockIcons.INSULATION_TINY;
        if (thickness < 0.499F) return Textures.BlockIcons.INSULATION_SMALL;
        if (thickness < 0.624F) return Textures.BlockIcons.INSULATION_MEDIUM;
        if (thickness < 0.749F) return Textures.BlockIcons.INSULATION_MEDIUM_PLUS;
        if (thickness < 0.874F) return Textures.BlockIcons.INSULATION_LARGE;
        return Textures.BlockIcons.INSULATION_HUGE;
    }

    // ==================== GT 连接：在原生规则上追加 AE2 设备 ====================

    @Override
    public boolean canConnect(ForgeDirection side, TileEntity neighbor) {
        return super.canConnect(side, neighbor) || isAENeighbor(side, neighbor);
    }

    private static boolean isAENeighbor(ForgeDirection side, TileEntity neighbor) {
        if (!(neighbor instanceof IGridHost host)) return false;
        if (neighbor instanceof IGregTechTileEntity) return false; // GT 管道/机器按 GT 原生规则处理
        return host.getCableConnectionType(side.getOpposite()) != AECableType.NONE
            || host.getGridNode(side.getOpposite()) != null;
    }

    @Override
    public int connect(ForgeDirection side) {
        // GT 每 20 tick 的 checkConnections() 会对已连接面重复调用 connect；连接未变化时不重建频道组/AE 节点
        byte before = mConnections;
        int result = super.connect(side);
        if (mConnections != before) onConnectionsChanged();
        return result;
    }

    @Override
    public void disconnect(ForgeDirection side) {
        byte before = mConnections;
        super.disconnect(side);
        if (mConnections != before) onConnectionsChanged();
    }

    private void onConnectionsChanged() {
        invalidateGroup();
        if (!isServer()) return;
        dropEnergyNetwork(true);
        wake();
        if (gridNode == null) {
            ensureGridNode();
            return;
        }
        List<IGridConnection> stale = new ArrayList<>();
        for (IGridConnection connection : gridNode.getConnections()) {
            ForgeDirection dir = connection.getDirection(gridNode);
            if (dir != ForgeDirection.UNKNOWN && !isConnectedAtSide(dir)) stale.add(connection);
        }
        for (IGridConnection connection : stale) connection.destroy();
        gridNode.updateState();
    }

    // ==================== 生命周期 ====================

    @Override
    public void onFirstTick(IGregTechTileEntity base) {
        super.onFirstTick(base);
        if (base.isServerSide()) ensureGridNode();
    }

    @Override
    public void onColorChangeServer(byte color) {
        super.onColorChangeServer(color);
        invalidateGroup();
        dropEnergyNetwork(true);
        wake();
        if (gridNode != null) gridNode.updateState();
    }

    @Override
    public void onRemoval() {
        dropEnergyNetwork(false);
        destroyGridNode();
        super.onRemoval();
    }

    @Override
    public void onUnload() {
        dropEnergyNetwork(false);
        if (gridNode != null) {
            pendingGridData = new NBTTagCompound();
            gridNode.saveToNBT(TAG_GRID, pendingGridData);
        }
        destroyGridNode();
        super.onUnload();
    }

    // ==================== 0 tick：GT 原生停 tick / 唤醒 ====================

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        // GT 在 timer 10 时加入 IC2 电网并同步方块；之后只要没有待处理的连接检查就移出 tick 列表（有覆盖板时 GT 自己会拒绝）
        if (base.isServerSide() && tick > 30 && tick >= awakeUntil && !mCheckConnections) base.tryDisableTicking();
    }

    /** 临时恢复 tick，让 GT 处理连接同步、连接检查与覆盖板。 */
    private void wake() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !isServer()) return;
        awakeUntil = base.getTimer() + 5;
        base.enableTicking();
    }

    @Override
    public void setCheckConnections() {
        // GT 在相邻方块变化时调用
        super.setCheckConnections();
        if (energyNetwork != null) energyNetwork.markEndpointsDirty();
        wake();
    }

    @Override
    protected void onCoverChangedServer() {
        super.onCoverChangedServer();
        if (energyNetwork != null) energyNetwork.markEndpointsDirty();
        wake();
    }

    @Override
    public void onMachineBlockUpdate() {
        // GT 线缆拓扑更新的广播会经过所有相连的 MTECable：相邻普通 GT 线缆的节点图可能已过期
        super.onMachineBlockUpdate();
        CableNetworkManager.INSTANCE.markGtTopologyChanged();
        if (energyNetwork != null) energyNetwork.markEndpointsDirty();
    }

    // ==================== 传电：万用电网（自适应降压） ====================

    @Override
    public long injectEnergyUnits(ForgeDirection side, long voltage, long amperage) {
        return receiveEnergy(side, voltage, amperage);
    }

    @Override
    public long transferElectricity(ForgeDirection side, long voltage, long amperage,
        HashSet<TileEntity> alreadyPassedSet) {
        return receiveEnergy(side, voltage, amperage);
    }

    private long receiveEnergy(ForgeDirection side, long voltage, long amperage) {
        if (burnedOut || amperage <= 0 || voltage <= 0 || !isServer()) return 0L;
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (side != ForgeDirection.UNKNOWN) {
            if (!isConnectedAtSide(side) || !base.getCoverAtSide(side)
                .letsEnergyIn()) return 0L;
        }
        UniversalEnergyNetwork net = getOrCreateEnergyNetwork();
        if (net == null) return 0L;
        Object source = side == ForgeDirection.UNKNOWN ? null : base.getTileEntityAtSide(side);
        long used = net.injectEnergy(voltage, amperage, source);
        if (used > 0L || net.getTransferredEUThisTick() > 0L) CableNetworkManager.INSTANCE.markActiveThisTick(net);
        return used;
    }

    /** 供 Mixin 回答 GT 的 inputEnergyFrom：已连接面受电。 */
    public boolean acceptsEnergyFrom(ForgeDirection side) {
        return !burnedOut && (side == ForgeDirection.UNKNOWN || isConnectedAtSide(side));
    }

    public UniversalEnergyNetwork getOrCreateEnergyNetwork() {
        if (energyNetwork == null && !burnedOut && isServer()) CableNetworkManager.INSTANCE.rebuildImmediate(this);
        return energyNetwork;
    }

    public UniversalEnergyNetwork getEnergyNetwork() {
        return energyNetwork;
    }

    public void setEnergyNetwork(UniversalEnergyNetwork network) {
        this.energyNetwork = network;
    }

    /** 拓扑变化：整张网作废（下次注电时惰性重建），可选地在下一 tick 立即重建以执行混接烧线规则。 */
    private void dropEnergyNetwork(boolean scheduleRebuild) {
        UniversalEnergyNetwork old = energyNetwork;
        energyNetwork = null;
        if (old != null) {
            for (ICableNode node : old.getNodes()) {
                if (node instanceof MTEUniversalCable cable) cable.energyNetwork = null;
            }
        }
        if (scheduleRebuild && !burnedOut && isServer()) CableNetworkManager.INSTANCE.scheduleTopologyRebuild(this);
    }

    @Override
    public CableTier getTier() {
        return tier;
    }

    @Override
    public CableSize getSize() {
        return size;
    }

    @Override
    public boolean isNodeValid() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return !burnedOut && base != null
            && base.getMetaTileEntity() == this
            && !((TileEntity) base).isInvalid();
    }

    @Override
    public void collectEndpoints(List<IEnergyEndpoint> out) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !isServer()) return;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (!isConnectedAtSide(side) || !base.getCoverAtSide(side)
                .letsEnergyOut()) continue;
            IEnergyEndpoint endpoint = WorldEndpointAdapters
                .create((TileEntity) base, base.getTileEntityAtSide(side), side.getOpposite());
            if (endpoint != null) out.add(endpoint);
        }
    }

    @Override
    public void onBurnout(BurnoutReason reason) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (burnedOut || base == null || !isServer()) return;
        burnedOut = true;
        energyNetwork = null;
        if (UniversalConfig.enableBurnoutFireEffect) {
            base.setToFire();
        } else {
            base.getWorld()
                .setBlockToAir(base.getXCoord(), base.getYCoord(), base.getZCoord());
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        if (gridNode != null) gridNode.saveToNBT(TAG_GRID, tag);
        else if (pendingGridData != null && pendingGridData.hasKey(TAG_GRID))
            tag.setTag(TAG_GRID, pendingGridData.getCompoundTag(TAG_GRID));
        tag.setInteger(TAG_OWNER, ownerId);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        if (tag.hasKey(TAG_GRID)) {
            pendingGridData = new NBTTagCompound();
            pendingGridData.setTag(TAG_GRID, tag.getCompoundTag(TAG_GRID));
        }
        ownerId = tag.hasKey(TAG_OWNER) ? tag.getInteger(TAG_OWNER) : -1;
    }

    /** 玩家放置时记录 AE2 安全归属，与原生 ME 线缆一致。 */
    public void setOwner(EntityPlayer player) {
        ownerId = AEApi.instance().registries().players().getID(player);
        if (gridNode != null) gridNode.setPlayerID(ownerId);
    }

    private boolean isServer() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return base != null && base.isServerSide() && base.getWorld() != null;
    }

    private void ensureGridNode() {
        if (gridNode != null || !isServer()) return;
        gridNode = AEApi.instance().createGridNode(this);
        if (pendingGridData != null && pendingGridData.hasKey(TAG_GRID)) gridNode.loadFromNBT(TAG_GRID, pendingGridData);
        pendingGridData = null;
        if (ownerId >= 0) gridNode.setPlayerID(ownerId);
        gridNode.updateState();
    }

    private void destroyGridNode() {
        invalidateGroup();
        if (gridNode != null) {
            gridNode.destroy();
            gridNode = null;
        }
    }

    // ==================== 由 BaseMetaPipeEntity Mixin 转交的 IGridHost ====================

    public IGridNode getGridNode(ForgeDirection dir) {
        if (!isServer()) return null;
        if (dir != ForgeDirection.UNKNOWN && !isConnectedAtSide(dir)) return null;
        ensureGridNode();
        return gridNode;
    }

    public AECableType getCableConnectionType(ForgeDirection dir) {
        return isConnectedAtSide(dir) ? AECableType.DENSE : AECableType.NONE;
    }

    public void securityBreak() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) {
            base.getWorld().func_147480_a(base.getXCoord(), base.getYCoord(), base.getZCoord(), true);
        }
    }

    // ==================== AE2 IGridBlock ====================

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
        return new DimensionalCoord((TileEntity) getBaseMetaTileEntity());
    }

    @Override
    public AEColor getGridColor() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        byte color = base == null ? -1 : base.getColorization();
        return color >= 0 && color < 16 ? AEColor.values()[color] : AEColor.Transparent;
    }

    @Override
    public void onGridNotification(GridNotification notification) {}

    @Override
    public void setNetworkStatus(IGrid grid, int channelsInUse) {}

    @Override
    public EnumSet<ForgeDirection> getConnectableSides() {
        EnumSet<ForgeDirection> sides = EnumSet.noneOf(ForgeDirection.class);
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            if (isConnectedAtSide(side)) sides.add(side);
        }
        return sides;
    }

    @Override
    public IGridHost getMachine() {
        return (IGridHost) getBaseMetaTileEntity();
    }

    @Override
    public void gridChanged() {}

    @Override
    public ItemStack getMachineRepresentation() {
        return getStackForm(1L);
    }

    // ==================== 万用频道组：相互连通的万用线缆共用 1 个上游频道 ====================

    @Override
    public Object getUniversalChannelGroupKey() {
        if (group == null || !group.valid) rebuildGroup();
        return group;
    }

    public int getHostedAEDeviceCount() {
        return UniversalChannelStats.getDeviceCount(getUniversalChannelGroupKey());
    }

    private void invalidateGroup() {
        if (group != null) group.valid = false;
        group = null;
    }

    private void rebuildGroup() {
        Group fresh = new Group();
        ArrayDeque<MTEUniversalCable> queue = new ArrayDeque<>();
        group = fresh;
        queue.add(this);
        while (!queue.isEmpty()) {
            MTEUniversalCable cable = queue.poll();
            IGregTechTileEntity base = cable.getBaseMetaTileEntity();
            if (base == null) continue;
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (!cable.isConnectedAtSide(side)) continue;
                if (!(base.getTileEntityAtSide(side) instanceof IGregTechTileEntity other)) continue;
                if (other.getMetaTileEntity() instanceof MTEUniversalCable next && next.group != fresh
                    && next.isConnectedAtSide(side.getOpposite())) {
                    if (next.group != null) next.group.valid = false;
                    next.group = fresh;
                    queue.add(next);
                }
            }
        }
    }

    /** 频道组身份对象，连接变化时作废并在下次寻路时重新洪泛。 */
    static final class Group {

        boolean valid = true;
    }

    // ==================== WAILA：在 GT 原生信息后追加 ME 信息 ====================

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setBoolean("ucMeOnline", gridNode != null && gridNode.isActive());
        tag.setInteger("ucMeDevices", getHostedAEDeviceCount());
    }

    @Override
    public void getWailaBody(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        super.getWailaBody(stack, tip, accessor, config);
        NBTTagCompound tag = accessor.getNBTData();
        if (tag == null || !tag.hasKey("ucMeDevices")) return;
        tip.add(StatCollector.translateToLocalFormatted(
            tag.getBoolean("ucMeOnline") ? "gtnhuniversalcable.waila.me.online" : "gtnhuniversalcable.waila.me.offline",
            tag.getInteger("ucMeDevices")));
    }
}
