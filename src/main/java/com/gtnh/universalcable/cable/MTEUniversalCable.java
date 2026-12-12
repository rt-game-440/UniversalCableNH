package com.gtnh.universalcable.cable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.ae2.CableGridBlock;
import com.gtnh.universalcable.ae2.CableParts;
import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.ae2.UniversalChannelStats;
import com.gtnh.universalcable.client.GlassCableRenderer;
import com.gtnh.universalcable.client.PartRenderer;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.IEnergyEndpoint;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.network.WorldEndpointAdapters;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.implementations.parts.IPartCable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridNotification;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.client.render.BusRenderHelper;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import appeng.parts.p2p.IPartGT5Power;
import appeng.util.Platform;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTECable;
import gregtech.api.render.ISBRInventoryContext;
import gregtech.api.render.ISBRWorldContext;
import io.netty.buffer.ByteBuf;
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
// 旧版 GregTech_*.lang 缓存了各规格的固定安培数，物品提示应直接读取 getDescription()。
@IMetaTileEntity.SkipGenerateDescription
public class MTEUniversalCable extends MTECable implements IGridBlock, IUniversalChannelNode, ICableNode {

    // 所有历史 ID 共用正式 2x 线缆的选框和碰撞宽度。
    private static final float CABLE_THICKNESS = 6 / 16F;
    private static final String TAG_GRID = "uc_grid";
    private static final String TAG_OWNER = "uc_owner";

    public final CableTier tier;
    public final CableSize size;

    private static final String TAG_PARTS = "uc_parts";
    private CableParts parts;
    private CableGridBlock gridBlock;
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
            CABLE_THICKNESS,
            superconductor(tier),
            0L,
            Long.MAX_VALUE,
            tier.maxVoltage,
            true,
            false);
        this.tier = tier;
        this.size = size;
    }

    /** 世界内实例构造（由 {@link #newMetaEntity} 调用）。 */
    protected MTEUniversalCable(String name, CableTier tier, CableSize size) {
        super(name, CABLE_THICKNESS, superconductor(tier), 0L, Long.MAX_VALUE, tier.maxVoltage, true, false);
        this.tier = tier;
        this.size = size;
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

    // ==================== 名称、描述、外观 ====================

    @Override
    public String getLocalizedName() {
        // GT 客户端在父类构造期间就会读取描述，此时子类字段尚未赋值
        if (tier == null) return mName;
        return StatCollector.translateToLocalFormatted("gtnhuniversalcable.cable.name", tier.tierName);
    }

    @Override
    public boolean shouldSkipMaterialTooltip() {
        return true;
    }

    @Override
    public String[] getDescription() {
        if (tier == null) return new String[0];
        return new String[] { voltageText(), StatCollector.translateToLocal("tooltip.gtnhuniversalcable.amperage"),
            StatCollector.translateToLocal("gtnhuniversalcable.cable.desc.me"),
            StatCollector.translateToLocal("gtnhuniversalcable.cable.desc.channel") };
    }

    private String voltageText() {
        return StatCollector.translateToLocalFormatted("tooltip.gtnhuniversalcable.voltage",
            String.format("%,d", tier.maxVoltage), tier.tierName);
    }

    private long throughput() {
        return energyNetwork == null ? 0L : energyNetwork.getLastTickTransferredEU();
    }

    private static String throughputText(long eut) {
        return StatCollector.translateToLocalFormatted("waila.gtnhuniversalcable.throughput", String.format("%,d", eut));
    }

    @Override
    public String[] getInfoData() {
        return new String[] { voltageText(), throughputText(throughput()) };
    }

    // 仅在有覆盖板时委托 GT 绘制覆盖板，管体单独由 GlassCableRenderer 负责。
    private static final ITexture[] NO_PIPE = new ITexture[0];

    @Override
    public ITexture[] getTexture(IGregTechTileEntity base, ForgeDirection side, int facing, int colorIndex,
        boolean connected, boolean redstone) {
        return NO_PIPE;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean renderInInventory(ISBRInventoryContext ctx) {
        GlassCableRenderer.inventory(ctx, tier);
        return true;
    }

    public CableParts parts() { return parts; }

    public CableParts ensureParts() {
        if (parts == null) parts = new CableParts(this);
        return parts;
    }

    public void clearParts() {
        if (parts != null) parts.removeFromWorld();
        parts = null;
    }

    public boolean hasPart(ForgeDirection side) {
        return parts != null && side != null && parts.getPart(side) != null;
    }

    public boolean hasGtPort(ForgeDirection side) {
        return hasPart(side) && parts.getPart(side) instanceof IPartGT5Power;
    }

    public boolean blockedForConnection(ForgeDirection side) {
        return hasPart(side) || getBaseMetaTileEntity().hasCoverAtSide(side);
    }

    // GT 的客户端连接包只更新 BaseMetaPipeEntity，不更新 MTE 的同名字段。
    @Override
    public boolean isConnectedAtSide(ForgeDirection side) {
        if (getBaseMetaTileEntity() instanceof BaseMetaPipeEntity base && base.isClientSide())
            return (base.mConnections & side.flag) != 0;
        return super.isConnectedAtSide(side);
    }

    public boolean freeFace(ForgeDirection side) {
        return side != null && side != ForgeDirection.UNKNOWN && !blockedForConnection(side) && !isConnectedAtSide(side);
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection target, EntityPlayer player,
        float x, float y, float z, ItemStack tool) {
        if (blockedForConnection(target) && !isConnectedAtSide(target)) return false;
        return super.onWireCutterRightClick(side, target, player, x, y, z, tool);
    }

    @Override
    public boolean allowCoverOnSide(ForgeDirection side, ItemStack cover) {
        return !hasPart(side) && !isConnectedAtSide(side) && super.allowCoverOnSide(side, cover);
    }

    public boolean canMount(ItemStack stack, ForgeDirection side) {
        if (!freeFace(side) || stack == null || !(stack.getItem() instanceof IPartItem item)) return false;
        IPart part = item.createPartFromItemStack(stack.copy());
        return part != null && !(part instanceof IPartCable) && part.canBePlacedOn(BusSupport.CABLE);
    }

    public boolean canEdit(EntityPlayer player) {
        if (player == null || !Platform.hasPermissions(getLocation(), player)) return false;
        IGridNode node = getGridNode(ForgeDirection.UNKNOWN);
        if (node == null || node.getGrid() == null) return false;
        ISecurityGrid security = node.getGrid().getCache(ISecurityGrid.class);
        if (!security.hasPermission(player, SecurityPermissions.BUILD)) return false;
        return security.isAvailable() || ownerId == AEApi.instance().registries().players().getID(player);
    }

    /** 检查玩家是否有权升级该线缆（若接入带安全终端的 ME 网络则校验 BUILD 权限，未连安全网络时仅校验方块权限）。 */
    public boolean canUpgrade(EntityPlayer player) {
        if (player == null || !Platform.hasPermissions(getLocation(), player)) return false;
        IGridNode node = getGridNode(ForgeDirection.UNKNOWN);
        if (node != null && node.getGrid() != null) {
            ISecurityGrid security = node.getGrid().getCache(ISecurityGrid.class);
            if (security != null && security.isAvailable() && !security.hasPermission(player, SecurityPermissions.BUILD)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 原地零中断热替换至目标等级标准线缆：
     * 完整保留 {@link BaseMetaPipeEntity}、连接面、GT 覆盖板、染色、侧面 AE 部件与 AE2 {@link IGridNode}，
     * 绝不销毁节点或触发断连。调用方需在整串替换后原子刷新共享 {@link UniversalEnergyNetwork}。
     */
    public MTEUniversalCable hotSwapToTier(CableTier targetTier, UniversalEnergyNetwork sharedNet) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !isServer() || burnedOut) return this;

        int newId = UniversalCables.id(targetTier, UniversalCables.STANDARD);
        MTEUniversalCable next = (MTEUniversalCable) UniversalCables.get(targetTier, UniversalCables.STANDARD)
            .newMetaEntity(base);

        next.mConnections = this.mConnections;
        next.gridBlock = this.gridBlock;
        next.gridNode = this.gridNode;
        next.pendingGridData = this.pendingGridData;
        next.ownerId = this.ownerId;
        next.group = this.group;
        next.parts = this.parts;
        next.energyNetwork = sharedNet;

        if (next.gridBlock != null) next.gridBlock.rebind(next);
        if (next.parts != null) next.parts.rebind(next);

        // 清空旧实例持有的共享状态引用，避免后续误触发释放。
        this.gridBlock = null;
        this.gridNode = null;
        this.pendingGridData = null;
        this.group = null;
        this.parts = null;
        this.energyNetwork = null;

        base.setMetaTileID((short) newId);
        next.setBaseMetaTileEntity(base);
        base.markDirty();
        base.issueTileUpdate();
        base.getWorld().markBlockForUpdate(base.getXCoord(), base.getYCoord(), base.getZCoord());
        next.wake();
        CableNetworkManager.INSTANCE.replacePendingRebuild(this, next);
        return next;
    }

    @Override
    public void onLeftclick(IGregTechTileEntity base, EntityPlayer player) {
        // GT 潜行左键换线直接替换 MTE，不触发 breakBlock。先拆部件再换线，避免吞掉库存。
        if (parts == null || parts.isEmpty()) super.onLeftclick(base, player);
    }

    @Override
    public void onBlockDestroyed() {
        if (parts != null && isServer()) {
            var drops = parts.getDrops(new ArrayList<>());
            IGregTechTileEntity base = getBaseMetaTileEntity();
            clearParts();
            Platform.spawnDrops(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord(), drops);
        }
        super.onBlockDestroyed();
    }

    @Override
    public void writeToStream(ByteBuf buffer) {
        super.writeToStream(buffer);
        boolean present = parts != null && !parts.isEmpty();
        buffer.writeBoolean(present);
        try {
            if (present) parts.writeToStream(buffer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void readFromStream(ByteBuf buffer) {
        super.readFromStream(buffer);
        try {
            if (buffer.readBoolean()) {
                ensureParts().readFromStream(buffer);
                parts.updateLight();
                PartRenderer.track(parts);
            } else if (parts != null) {
                clearParts();
                var base = getBaseMetaTileEntity();
                base.getWorld().func_147451_t(base.getXCoord(), base.getYCoord(), base.getZCoord());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean renderInWorld(ISBRWorldContext ctx) {
        var base = getBaseMetaTileEntity();
        if (base == null) return false;
        for (var side : ForgeDirection.VALID_DIRECTIONS) {
            if (base.hasCoverAtSide(side)) {
                super.renderInWorld(ctx);
                break;
            }
        }
        GlassCableRenderer.world(ctx, this);
        if (parts != null && ctx.canRenderInPass(pass -> pass == 0)) {
            BusRenderHelper.instances.get().setPass(0);
            parts.renderStatic(ctx.getBlockAccess(), base.getXCoord(), base.getYCoord(), base.getZCoord());
        }
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void onRandomDisplayTick(IGregTechTileEntity base) {
        super.onRandomDisplayTick(base);
        if (parts != null) {
            parts.randomDisplayTick(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord(), base.getWorld().rand);
        }
    }

    @Override
    public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB mask,
        List<AxisAlignedBB> result, Entity collider) {
        super.addCollisionBoxesToList(world, x, y, z, mask, result, collider);
        if (parts == null) return;
        for (var box : parts.getSelectedBoundingBoxesFromPool(false, false, collider, false)) {
            if (mask.intersectsWith(box.offset(x, y, z))) result.add(box);
        }
    }

    @Override
    public boolean onRightclick(IGregTechTileEntity base, EntityPlayer player, ForgeDirection side,
        float x, float y, float z) {
        ItemStack held = player != null ? player.getCurrentEquippedItem() : null;
        if (held != null && held.getItem() instanceof com.gtnh.universalcable.item.ItemUniversalUpgrader) {
            return false;
        }
        if (parts != null && parts.activate(player, Vec3.createVectorHelper(x, y, z))) return true;
        return super.onRightclick(base, player, side, x, y, z);
    }

    @Override
    public void onEntityCollidedWithBlock(World world, int x, int y, int z, Entity entity) {
        super.onEntityCollidedWithBlock(world, x, y, z, entity);
        if (parts != null) parts.onEntityCollision(entity);
    }

    // ==================== 侧面接口与 P2P：只转发相应面的原生能力 ====================

    @Override
    public <T> T getCapability(Class<T> capability, ForgeDirection side) {
        if (hasPart(side)) {
            T value = parts.getPart(side).getCapability(capability, side);
            if (value != null) return value;
        }
        return super.getCapability(capability, side);
    }

    @Override
    public int getSizeInventory() { return parts == null ? 0 : parts.inventory.getSizeInventory(); }

    @Override
    public ItemStack getStackInSlot(int slot) { return parts == null ? null : parts.inventory.getStackInSlot(slot); }

    @Override
    public ItemStack decrStackSize(int slot, int amount) {
        return parts == null ? null : parts.inventory.decrStackSize(slot, amount);
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (parts != null) parts.inventory.setInventorySlotContents(slot, stack);
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        return parts == null ? GTValues.emptyIntArray : parts.inventory.getAccessibleSlotsFromSide(side);
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return slot >= 0 && slot < getSizeInventory() && parts.inventory.isItemValidForSlot(slot, stack);
    }

    @Override
    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        return parts != null && parts.inventory.canInsertItem(slot, stack, side);
    }

    @Override
    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        return parts != null && parts.inventory.canExtractItem(slot, stack, side);
    }

    public IFluidHandler fluidPort(ForgeDirection side) {
        return parts != null && parts.getPart(side) instanceof IFluidHandler port ? port : null;
    }

    @Override
    public boolean isLiquidInput(ForgeDirection side) { return fluidPort(side) != null; }

    @Override
    public boolean isLiquidOutput(ForgeDirection side) { return fluidPort(side) != null; }

    @Override
    public boolean canFill(ForgeDirection side, Fluid fluid) {
        IFluidHandler port = fluidPort(side);
        return port != null && port.canFill(side, fluid);
    }

    @Override
    public boolean canDrain(ForgeDirection side, Fluid fluid) {
        IFluidHandler port = fluidPort(side);
        return port != null && port.canDrain(side, fluid);
    }

    @Override
    public int fill(ForgeDirection side, FluidStack fluid, boolean commit) {
        IFluidHandler port = fluidPort(side);
        return port == null ? 0 : port.fill(side, fluid, commit);
    }

    @Override
    public FluidStack drain(ForgeDirection side, FluidStack fluid, boolean commit) {
        IFluidHandler port = fluidPort(side);
        return port == null ? null : port.drain(side, fluid, commit);
    }

    @Override
    public FluidStack drain(ForgeDirection side, int amount, boolean commit) {
        IFluidHandler port = fluidPort(side);
        return port == null ? null : port.drain(side, amount, commit);
    }

    @Override
    public FluidTankInfo[] getTankInfo(ForgeDirection side) {
        IFluidHandler port = fluidPort(side);
        return port == null ? GTValues.emptyFluidTankInfo : port.getTankInfo(side);
    }

    // ==================== GT 连接：在原生规则上追加 AE2 设备 ====================

    @Override
    public boolean canConnect(ForgeDirection side, TileEntity neighbor) {
        return super.canConnect(side, neighbor) || isAENeighbor(side, neighbor);
    }

    private static boolean isAENeighbor(ForgeDirection side, TileEntity neighbor) {
        if (!(neighbor instanceof IGridHost host)) return false;
        if (neighbor instanceof BaseMetaPipeEntity) return false; // GT 管道按 GT 原生规则处理
        ForgeDirection face = side.getOpposite();
        if (neighbor instanceof IGregTechTileEntity) {
            // GT 机器以 AE 代理开放的面为准（ME 仓室默认只开放正面，剪线钳可改为全部面）。
            // 不看 getCableConnectionType：仓室没有实现它依赖的 isOutputFacing，恒为 NONE；
            // 也不看节点：读档时仓室节点可能尚未就绪，会被 GT 的连接检查断开。
            if (!(neighbor instanceof IGridProxyable proxyable)) return false;
            AENetworkProxy proxy = proxyable.getProxy();
            return proxy != null && proxy.getConnectableSides()
                .contains(face);
        }
        return host.getCableConnectionType(face) != AECableType.NONE || host.getGridNode(face) != null;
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
        // GT 改连接位时不标脏区块：区块若在接线前刚存过盘，重进存档后这一面会丢
        getBaseMetaTileEntity().markDirty();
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
        if (base.isServerSide()) {
            ensureGridNode();
            if (parts != null) parts.addToWorld();
        }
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
        if (parts != null) parts.removeFromWorld();
        dropEnergyNetwork(false);
        destroyGridNode();
        super.onRemoval();
    }

    @Override
    public void onUnload() {
        if (parts != null) parts.removeFromWorld();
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
        if (parts != null && parts.isInWorld()) parts.onNeighborChanged();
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
        if (parts != null && parts.getPart(side) instanceof IPartGT5Power port)
            return port.injectEnergyUnits(voltage, amperage);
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
        if (parts != null && parts.getPart(side) instanceof IPartGT5Power port) return port.inputEnergy();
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
    public IEnergyEndpoint gridEndpoint() {
        IGridNode node = getGridNode(ForgeDirection.UNKNOWN);
        return node == null || node.getGrid() == null ? null : WorldEndpointAdapters.gridFeed(node);
    }

    @Override
    public void onBurnout(BurnoutReason reason) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (burnedOut || base == null || !isServer()) return;
        burnedOut = true;
        energyNetwork = null;
        if (UniversalConfig.enableBurnoutFireEffect && (parts == null || parts.evacuateBeforeFire())) {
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
        if (parts != null && !parts.isEmpty()) {
            NBTTagCompound data = new NBTTagCompound();
            parts.writeToNBT(data);
            tag.setTag(TAG_PARTS, data);
        }
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        clearParts();
        if (tag.hasKey(TAG_PARTS)) ensureParts().readFromNBT(tag.getCompoundTag(TAG_PARTS));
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
        if (gridBlock == null) gridBlock = new CableGridBlock(this);
        gridNode = AEApi.instance().createGridNode(gridBlock);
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
        gridBlock = null;
    }

    // ==================== 由 BaseMetaPipeEntity Mixin 转交的 IGridHost ====================

    public IGridNode getGridNode(ForgeDirection dir) {
        if (!isServer()) return null;
        if (hasPart(dir)) return parts.getGridNode(dir);
        if (dir != ForgeDirection.UNKNOWN && !isConnectedAtSide(dir)) return null;
        ensureGridNode();
        return gridNode;
    }

    public AECableType getCableConnectionType(ForgeDirection dir) {
        if (hasPart(dir)) return parts.getCableConnectionType(dir);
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
        return new DimensionalCoord((TileEntity) getBaseMetaTileEntity());
    }

    @Override
    public AEColor getGridColor() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        byte color = base == null ? -1 : base.getColorization();
        return com.gtnh.universalcable.hatch.UniversalIO.aeColor(color);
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

    // ==================== WAILA：电压、整网实时吞吐与 ME 信息 ====================

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        tag.setLong("uc_eut", throughput());
        tag.setBoolean("ucMeOnline", gridNode != null && gridNode.isActive());
        tag.setInteger("ucMeDevices", getHostedAEDeviceCount());
    }

    @Override
    public void getWailaBody(ItemStack stack, List<String> tip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        tip.add(voltageText());
        NBTTagCompound tag = accessor.getNBTData();
        if (tag == null || !tag.hasKey("ucMeDevices")) return;
        tip.add(throughputText(tag.getLong("uc_eut")));
        tip.add(StatCollector.translateToLocalFormatted(
            tag.getBoolean("ucMeOnline") ? "gtnhuniversalcable.waila.me.online" : "gtnhuniversalcable.waila.me.offline",
            tag.getInteger("ucMeDevices")));
    }
}
