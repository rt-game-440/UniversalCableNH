package com.gtnh.universalcable.upgrade;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.AEApi;
import appeng.api.config.SecurityPermissions;
import appeng.api.features.ILocatable;
import appeng.api.features.INetworkEncodable;
import appeng.api.features.IWirelessTermHandler;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AECableType;

/**
 * 综合解析玩家本次升级可访问的 ME 网络（按优先级收集并按 {@link IGrid} 对象身份去重）：
 * <ol>
 * <li>目标线缆或无线收发器自身连接的 ME 网络；</li>
 * <li>升级工具自身绑定（ME 安全终端）的 ME 网络；</li>
 * <li>玩家背包内已绑定的 AE2 无线终端所连的 ME 网络。</li>
 * </ol>
 * 每个网络均严格校验供电（{@link IEnergyGrid#isNetworkPowered()}）与安全权限（{@link ISecurityGrid}）。
 */
public final class MEGridResolver {

    public static final class ResolvedGrid {

        public final IGrid grid;
        public final IEnergyGrid energyGrid;
        public final IMEMonitor<IAEItemStack> itemMonitor;
        public final BaseActionSource actionSource;
        public final boolean canExtract;
        public final boolean canInject;

        ResolvedGrid(IGrid grid, IEnergyGrid energyGrid, IMEMonitor<IAEItemStack> itemMonitor,
            BaseActionSource actionSource, boolean canExtract, boolean canInject) {
            this.grid = grid;
            this.energyGrid = energyGrid;
            this.itemMonitor = itemMonitor;
            this.actionSource = actionSource;
            this.canExtract = canExtract;
            this.canInject = canInject;
        }
    }

    private static final class NodeActionHost implements IActionHost {

        private final IGridNode node;

        NodeActionHost(IGridNode node) {
            this.node = node;
        }

        @Override
        public IGridNode getActionableNode() {
            return node;
        }

        @Override
        public IGridNode getGridNode(ForgeDirection dir) {
            return node;
        }

        @Override
        public AECableType getCableConnectionType(ForgeDirection dir) {
            return AECableType.NONE;
        }

        @Override
        public void securityBreak() {}
    }

    private MEGridResolver() {}

    public static List<ResolvedGrid> resolve(EntityPlayer player, ItemStack toolStack,
        Collection<IGridNode> targetNodes) {
        if (player == null) return Collections.emptyList();

        List<ResolvedGrid> result = new ArrayList<>();
        Set<IGrid> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        // 1. 目标线缆 / 无线收发器自身所连 ME 网络
        if (targetNodes != null) {
            for (IGridNode node : targetNodes) {
                tryAddNode(node, player, seen, result);
            }
        }

        // 2. 升级工具自身绑定的 ME 网络
        if (toolStack != null) {
            tryAddEncodedStack(toolStack, player, seen, result);
        }

        // 3. 玩家背包中已绑定的 AE2 无线终端 / 可编码设备
        ItemStack[] main = player.inventory.mainInventory;
        if (main != null) {
            for (ItemStack stack : main) {
                if (stack == null || stack == toolStack) continue;
                tryAddWirelessStack(stack, player, seen, result);
            }
        }

        return result;
    }

    private static void tryAddWirelessStack(ItemStack stack, EntityPlayer player, Set<IGrid> seen,
        List<ResolvedGrid> out) {
        IWirelessTermHandler handler = AEApi.instance().registries().wireless().getWirelessTerminalHandler(stack);
        if (handler != null) {
            String key = handler.getEncryptionKey(stack);
            tryAddByEncryptionKey(key, player, seen, out);
            return;
        }
        tryAddEncodedStack(stack, player, seen, out);
    }

    private static void tryAddEncodedStack(ItemStack stack, EntityPlayer player, Set<IGrid> seen,
        List<ResolvedGrid> out) {
        if (stack.getItem() instanceof INetworkEncodable encodable) {
            tryAddByEncryptionKey(encodable.getEncryptionKey(stack), player, seen, out);
        }
    }

    private static void tryAddByEncryptionKey(String encKey, EntityPlayer player, Set<IGrid> seen,
        List<ResolvedGrid> out) {
        if (encKey == null || encKey.isEmpty()) return;
        long serial;
        try {
            serial = Long.parseLong(encKey);
        } catch (NumberFormatException ignored) {
            return;
        }
        ILocatable locatable = AEApi.instance().registries().locatable().getLocatableBy(serial);
        if (locatable instanceof IActionHost actionHost) {
            tryAddNode(actionHost.getActionableNode(), player, seen, out);
        } else if (locatable instanceof IGridHost gridHost) {
            tryAddNode(gridHost.getGridNode(ForgeDirection.UNKNOWN), player, seen, out);
        }
    }

    private static void tryAddNode(IGridNode node, EntityPlayer player, Set<IGrid> seen, List<ResolvedGrid> out) {
        if (node == null) return;
        IGrid grid = node.getGrid();
        if (grid == null || !seen.add(grid)) return;

        IEnergyGrid energyGrid = grid.getCache(IEnergyGrid.class);
        if (energyGrid == null || !energyGrid.isNetworkPowered()) return;

        IStorageGrid storageGrid = grid.getCache(IStorageGrid.class);
        if (storageGrid == null) return;
        IMEMonitor<IAEItemStack> monitor = storageGrid.getItemInventory();
        if (monitor == null) return;

        ISecurityGrid security = grid.getCache(ISecurityGrid.class);
        boolean canExtract = true;
        boolean canInject = true;
        if (security != null && security.isAvailable()) {
            canExtract = security.hasPermission(player, SecurityPermissions.EXTRACT);
            canInject = security.hasPermission(player, SecurityPermissions.INJECT);
        }
        if (!canExtract && !canInject) return;

        IActionHost host = node.getMachine() instanceof IActionHost ah ? ah : new NodeActionHost(node);
        BaseActionSource source = new PlayerSource(player, host);
        out.add(new ResolvedGrid(grid, energyGrid, monitor, source, canExtract, canInject));
    }
}
