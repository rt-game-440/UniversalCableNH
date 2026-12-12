package com.gtnh.universalcable.upgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.wireless.WirelessChannelInfo;
import com.gtnh.universalcable.wireless.WirelessNetworkManager;
import com.gtnh.universalcable.wireless.WirelessNetworkStorage;

import appeng.api.networking.IGridNode;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 万用升级工具服务端业务协调层：
 * <ul>
 * <li>识别点击目标是一串有线万用线缆、无线频道整组收发器还是未绑定单台收发器；</li>
 * <li>清理已加载区块中的无线脏节点记录；</li>
 * <li>执行权限校验、库存预览、原子扣/退、原地零中断热升级与本地化反馈。</li>
 * </ul>
 */
public final class UniversalUpgradeService {

    public static final class ExecutionFeedback {

        private final boolean success;
        private final String localizedMessage;
        private final UpgradeTransactionEngine.TransactionResult tx;

        public ExecutionFeedback(boolean success, String localizedMessage,
            UpgradeTransactionEngine.TransactionResult tx) {
            this.success = success;
            this.localizedMessage = localizedMessage;
            this.tx = tx;
        }

        public boolean success() { return success; }
        public String localizedMessage() { return localizedMessage; }
        public UpgradeTransactionEngine.TransactionResult tx() { return tx; }
    }

    private static final class ResolvedTarget {

        final UpgradePlan.TargetKind kind;
        final String channelName;
        final UUID channelId;
        final CableTier primaryTier;
        final List<MTEUniversalCable> cables;
        final List<TileEntityWirelessTransceiver> onlineTransceivers;
        final Map<WirelessChannelInfo.NodePos, CableTier> unloadedTransceivers;
        final List<IGridNode> targetMeNodes;
        final boolean hasAccess;

        ResolvedTarget(UpgradePlan.TargetKind kind, String channelName, UUID channelId, CableTier primaryTier,
            List<MTEUniversalCable> cables, List<TileEntityWirelessTransceiver> onlineTransceivers,
            Map<WirelessChannelInfo.NodePos, CableTier> unloadedTransceivers, List<IGridNode> targetMeNodes,
            boolean hasAccess) {
            this.kind = kind;
            this.channelName = channelName;
            this.channelId = channelId;
            this.primaryTier = primaryTier;
            this.cables = cables;
            this.onlineTransceivers = onlineTransceivers;
            this.unloadedTransceivers = unloadedTransceivers;
            this.targetMeNodes = targetMeNodes;
            this.hasAccess = hasAccess;
        }

        UpgradeTransactionEngine.TargetItemType itemType() {
            return kind == UpgradePlan.TargetKind.CABLE_LINE
                ? UpgradeTransactionEngine.TargetItemType.CABLE
                : UpgradeTransactionEngine.TargetItemType.WIRELESS_TRANSCEIVER;
        }

        Map<CableTier, Integer> computeOldTierCounts(CableTier targetTier) {
            EnumMap<CableTier, Integer> map = new EnumMap<>(CableTier.class);
            if (kind == UpgradePlan.TargetKind.CABLE_LINE) {
                for (MTEUniversalCable c : cables) {
                    if (c.getTier() != targetTier) {
                        map.merge(c.getTier(), 1, Integer::sum);
                    }
                }
            } else {
                for (TileEntityWirelessTransceiver wt : onlineTransceivers) {
                    if (wt.getTier() != targetTier) {
                        map.merge(wt.getTier(), 1, Integer::sum);
                    }
                }
                for (CableTier unloadedTier : unloadedTransceivers.values()) {
                    if (unloadedTier != targetTier) {
                        map.merge(unloadedTier, 1, Integer::sum);
                    }
                }
            }
            return map;
        }
    }

    private UniversalUpgradeService() {}

    /** 判断指定坐标方块是否为可升级目标（有线万用线缆或无线万用收发器）。 */
    public static boolean isUpgradeableTarget(World world, int x, int y, int z) {
        if (world == null) return false;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileEntityWirelessTransceiver) return true;
        return te instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEUniversalCable;
    }

    /** 推断打开面板时的默认推荐目标等级（优先下一级；若已为最高级 UMV 则选上一级）。 */
    public static CableTier defaultTargetTier(World world, int x, int y, int z) {
        CableTier current = getPrimaryTier(world, x, y, z);
        if (current == null) return CableTier.LuV;
        int ord = current.ordinal();
        if (ord + 1 < CableTier.VALUES.length) {
            return CableTier.VALUES[ord + 1];
        }
        return CableTier.VALUES[Math.max(0, ord - 1)];
    }

    public static CableTier getPrimaryTier(World world, int x, int y, int z) {
        if (world == null) return null;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileEntityWirelessTransceiver wt) {
            return wt.getTier();
        }
        if (te instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEUniversalCable cable) {
            return cable.getTier();
        }
        return null;
    }

    /** 生成只读升级预览计划（包含实时背包与去重 ME 网络库存检查）。 */
    public static UpgradePlan inspect(World world, int x, int y, int z, EntityPlayer player, ItemStack toolStack,
        CableTier targetTier) {
        ResolvedTarget resolved = resolveTarget(world, x, y, z, player);
        if (resolved == null) return null;

        CableTier effectiveTarget = targetTier != null ? targetTier : resolved.primaryTier;
        Map<CableTier, Integer> oldCounts = resolved.computeOldTierCounts(effectiveTarget);
        int required = 0;
        for (int n : oldCounts.values()) required += n;

        List<MEGridResolver.ResolvedGrid> meGrids = MEGridResolver.resolve(player, toolStack, resolved.targetMeNodes);
        PlayerInventoryAdapter adapter = new PlayerInventoryAdapter(player, meGrids);
        UpgradeTransactionEngine.UpgradeItemKey key = new UpgradeTransactionEngine.UpgradeItemKey(
            resolved.itemType(),
            effectiveTarget);
        boolean creative = player != null && player.capabilities.isCreativeMode;
        UpgradeTransactionEngine.PreviewStock stock = UpgradeTransactionEngine.preview(key, required, creative, adapter);

        int onlineCount = resolved.kind == UpgradePlan.TargetKind.CABLE_LINE
            ? resolved.cables.size()
            : resolved.onlineTransceivers.size();
        int unloadedCount = resolved.unloadedTransceivers.size();

        return new UpgradePlan(
            resolved.kind,
            resolved.channelName,
            resolved.primaryTier,
            effectiveTarget,
            onlineCount,
            unloadedCount,
            required,
            oldCounts,
            stock.inInventory(),
            stock.inMe(),
            stock.missing(),
            resolved.hasAccess,
            creative,
            meGrids.size());
    }

    /** 执行完整的一键热升级操作（含权限校验、材料扣除/回滚、无损热替换、旧物品返还与玩家提示）。 */
    public static ExecutionFeedback performUpgrade(World world, int x, int y, int z, EntityPlayer player,
        ItemStack toolStack, CableTier targetTier) {
        if (world == null || world.isRemote || player == null || targetTier == null) {
            return new ExecutionFeedback(false, "", null);
        }

        ResolvedTarget resolved = resolveTarget(world, x, y, z, player);
        if (resolved == null) {
            String msg = StatCollector.translateToLocal("msg.gtnhuniversalcable.upgrade.invalid_target");
            sendChat(player, EnumChatFormatting.RED, msg);
            return new ExecutionFeedback(false, msg, null);
        }

        if (!resolved.hasAccess) {
            String msg = StatCollector.translateToLocal("msg.gtnhuniversalcable.upgrade.no_permission");
            sendChat(player, EnumChatFormatting.RED, msg);
            return new ExecutionFeedback(false, msg, null);
        }

        Map<CableTier, Integer> oldCounts = resolved.computeOldTierCounts(targetTier);
        List<MEGridResolver.ResolvedGrid> meGrids = MEGridResolver.resolve(player, toolStack, resolved.targetMeNodes);
        PlayerInventoryAdapter adapter = new PlayerInventoryAdapter(player, meGrids);
        UpgradeTransactionEngine.UpgradeItemKey targetKey = new UpgradeTransactionEngine.UpgradeItemKey(
            resolved.itemType(),
            targetTier);
        boolean creative = player.capabilities.isCreativeMode;

        UpgradeTransactionEngine.TransactionResult tx = UpgradeTransactionEngine.execute(
            creative,
            targetKey,
            oldCounts,
            adapter,
            () -> applyHotSwap(resolved, targetTier));

        String targetItemName = PlayerInventoryAdapter.createStack(targetKey, 1).getDisplayName();

        return switch (tx.status()) {
            case NO_OP -> {
                String msg = StatCollector.translateToLocalFormatted(
                    "msg.gtnhuniversalcable.upgrade.already_tier",
                    targetTier.tierName);
                sendChat(player, EnumChatFormatting.YELLOW, msg);
                yield new ExecutionFeedback(false, msg, tx);
            }
            case INSUFFICIENT_MATERIALS, CONCURRENT_EXTRACT_FAILED -> {
                UpgradeTransactionEngine.PreviewStock latest = UpgradeTransactionEngine
                    .preview(targetKey, tx.required(), false, adapter);
                String msg = StatCollector.translateToLocalFormatted(
                    "msg.gtnhuniversalcable.upgrade.missing",
                    targetItemName,
                    tx.missing(),
                    tx.required(),
                    latest.inInventory(),
                    latest.inMe());
                sendChat(player, EnumChatFormatting.RED, msg);
                yield new ExecutionFeedback(false, msg, tx);
            }
            case SUCCESS -> {
                world.playSoundAtEntity(player, "random.orb", 0.6F, 1.15F);
                String msg;
                if (creative) {
                    msg = StatCollector.translateToLocalFormatted(
                        "msg.gtnhuniversalcable.upgrade.success_creative",
                        tx.required(),
                        targetTier.tierName);
                } else {
                    msg = StatCollector.translateToLocalFormatted(
                        "msg.gtnhuniversalcable.upgrade.success",
                        tx.required(),
                        targetTier.tierName,
                        tx.takenFromInventory(),
                        tx.takenFromMe(),
                        tx.returnedToInventory(),
                        tx.returnedToMe(),
                        tx.dropped());
                }
                sendChat(player, EnumChatFormatting.GREEN, msg);
                yield new ExecutionFeedback(true, msg, tx);
            }
        };
    }

    private static void applyHotSwap(ResolvedTarget resolved, CableTier targetTier) {
        if (resolved.kind == UpgradePlan.TargetKind.CABLE_LINE) {
            hotSwapCableLine(resolved.cables, targetTier);
        } else if (resolved.kind == UpgradePlan.TargetKind.WIRELESS_CHANNEL) {
            hotSwapWirelessChannel(resolved.channelId, resolved.onlineTransceivers, targetTier);
        } else {
            for (TileEntityWirelessTransceiver wt : resolved.onlineTransceivers) {
                if (wt.isNodeValid()) {
                    wt.hotSwapTier(targetTier);
                }
            }
        }
    }

    /** 原子热替换一整串万用线缆并保持电网与 AE2 网络零中断。 */
    public static List<MTEUniversalCable> hotSwapCableLine(List<MTEUniversalCable> cables, CableTier targetTier) {
        if (cables == null || cables.isEmpty()) return Collections.emptyList();

        UniversalEnergyNetwork sharedNet = null;
        for (MTEUniversalCable c : cables) {
            if (c.getEnergyNetwork() != null) {
                sharedNet = c.getEnergyNetwork();
                break;
            }
        }
        if (sharedNet == null) {
            sharedNet = new UniversalEnergyNetwork(targetTier);
        }

        List<MTEUniversalCable> swapped = new ArrayList<>(cables.size());
        for (MTEUniversalCable oldCable : cables) {
            if (!oldCable.isNodeValid()) continue;
            if (oldCable.getTier() == targetTier) {
                oldCable.setEnergyNetwork(sharedNet);
                swapped.add(oldCable);
            } else {
                swapped.add(oldCable.hotSwapToTier(targetTier, sharedNet));
            }
        }

        sharedNet.atomicReplaceNodesAndTier(swapped, targetTier);
        return swapped;
    }

    /** 原子热替换同频道全部在线收发器，并为未加载的已登记节点写入惰性升级状态。 */
    public static void hotSwapWirelessChannel(UUID channelId, List<TileEntityWirelessTransceiver> onlineTransceivers,
        CableTier targetTier) {
        Set<WirelessChannelInfo.NodePos> upgradedOnlinePos = new HashSet<>();
        for (TileEntityWirelessTransceiver wt : onlineTransceivers) {
            if (!wt.isNodeValid()) continue;
            wt.hotSwapTier(targetTier);
            upgradedOnlinePos.add(
                new WirelessChannelInfo.NodePos(
                    wt.getWorldObj().provider.dimensionId,
                    wt.xCoord,
                    wt.yCoord,
                    wt.zCoord));
        }
        if (channelId != null) {
            WirelessNetworkManager.INSTANCE.atomicUpgradeGroupTier(channelId, targetTier);
            WirelessNetworkStorage.get().applyChannelUpgrade(channelId, targetTier, upgradedOnlinePos);
        }
    }

    private static ResolvedTarget resolveTarget(World world, int x, int y, int z, EntityPlayer player) {
        if (world == null) return null;
        TileEntity te = world.getTileEntity(x, y, z);

        if (te instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEUniversalCable seed) {
            if (!seed.isNodeValid()) return null;
            List<MTEUniversalCable> cables = CableNetworkManager.INSTANCE.collectConnectedCables(seed);
            if (cables.isEmpty()) return null;
            boolean hasAccess = true;
            List<IGridNode> meNodes = new ArrayList<>();
            for (MTEUniversalCable c : cables) {
                if (player != null && !c.canUpgrade(player)) {
                    hasAccess = false;
                }
                IGridNode n = c.getGridNode(ForgeDirection.UNKNOWN);
                if (n != null && n.getGrid() != null) {
                    meNodes.add(n);
                }
            }
            return new ResolvedTarget(
                UpgradePlan.TargetKind.CABLE_LINE,
                "",
                null,
                seed.getTier(),
                cables,
                Collections.emptyList(),
                Collections.emptyMap(),
                meNodes,
                hasAccess);
        }

        if (te instanceof TileEntityWirelessTransceiver seed) {
            if (!seed.isNodeValid()) return null;
            UUID channelId = seed.getChannelId();
            if (channelId == null) {
                List<IGridNode> meNodes = new ArrayList<>();
                IGridNode node = seed.getInternalGridNode();
                if (node != null && node.getGrid() != null) meNodes.add(node);
                return new ResolvedTarget(
                    UpgradePlan.TargetKind.WIRELESS_SINGLE,
                    "",
                    null,
                    seed.getTier(),
                    Collections.emptyList(),
                    Collections.singletonList(seed),
                    Collections.emptyMap(),
                    meNodes,
                    true);
            }

            WirelessNetworkStorage storage = WirelessNetworkStorage.get();
            WirelessChannelInfo info = storage.getChannel(channelId);
            boolean hasAccess = info == null || player == null || info.canAccess(player.getUniqueID());

            // 获取当前所有已加载的在线节点（确保点击的 seed 在内）
            List<TileEntityWirelessTransceiver> online = new ArrayList<>(
                WirelessNetworkManager.INSTANCE.getOnlineNodes(channelId));
            if (!online.contains(seed)) {
                online.add(seed);
            }

            Set<WirelessChannelInfo.NodePos> onlinePos = new HashSet<>();
            List<IGridNode> meNodes = new ArrayList<>();
            for (TileEntityWirelessTransceiver wt : online) {
                if (!wt.isNodeValid()) continue;
                WirelessChannelInfo.NodePos pos = new WirelessChannelInfo.NodePos(
                    wt.getWorldObj().provider.dimensionId,
                    wt.xCoord,
                    wt.yCoord,
                    wt.zCoord);
                onlinePos.add(pos);
                storage.recordNode(channelId, pos.dim(), pos.x(), pos.y(), pos.z(), wt.getTier());
                IGridNode n = wt.getInternalGridNode();
                if (n != null && n.getGrid() != null) {
                    meNodes.add(n);
                }
            }

            // 整理未加载的已登记节点，并自动清理“已加载但不再是本频道收发器”的脏记录
            Map<WirelessChannelInfo.NodePos, CableTier> unloaded = new java.util.LinkedHashMap<>();
            if (info != null) {
                List<WirelessChannelInfo.NodePos> stale = new ArrayList<>();
                for (Map.Entry<WirelessChannelInfo.NodePos, CableTier> entry : info.knownNodes.entrySet()) {
                    WirelessChannelInfo.NodePos pos = entry.getKey();
                    if (onlinePos.contains(pos)) continue;

                    World targetWorld = DimensionManager.getWorld(pos.dim());
                    if (targetWorld != null && targetWorld.blockExists(pos.x(), pos.y(), pos.z())) {
                        TileEntity checkTe = targetWorld.getTileEntity(pos.x(), pos.y(), pos.z());
                        if (checkTe instanceof TileEntityWirelessTransceiver wt && wt.isNodeValid()
                            && channelId.equals(wt.getChannelId())) {
                            online.add(wt);
                            onlinePos.add(pos);
                            IGridNode n = wt.getInternalGridNode();
                            if (n != null && n.getGrid() != null) meNodes.add(n);
                        } else {
                            stale.add(pos);
                        }
                    } else {
                        unloaded.put(pos, entry.getValue());
                    }
                }
                for (WirelessChannelInfo.NodePos pos : stale) {
                    storage.removeNode(channelId, pos.dim(), pos.x(), pos.y(), pos.z());
                }
            }

            return new ResolvedTarget(
                UpgradePlan.TargetKind.WIRELESS_CHANNEL,
                seed.getChannelName(),
                channelId,
                seed.getTier(),
                Collections.emptyList(),
                online,
                unloaded,
                meNodes,
                hasAccess);
        }

        return null;
    }

    private static void sendChat(EntityPlayer player, EnumChatFormatting color, String text) {
        if (player != null && text != null && !text.isEmpty()) {
            player.addChatMessage(new ChatComponentText(color + "[万用线缆] " + text));
        }
    }
}
