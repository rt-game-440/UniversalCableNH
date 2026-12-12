package com.gtnh.universalcable.upgrade;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.cable.UniversalCables;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.storage.data.IAEItemStack;
import gregtech.api.GregTechAPI;

/**
 * 基于真实玩家背包与去重 AE2 ME 网络列表的 {@link InventoryAdapter} 实现。
 */
public final class PlayerInventoryAdapter implements InventoryAdapter {

    private final EntityPlayer player;
    private final List<MEGridResolver.ResolvedGrid> meGrids;

    public PlayerInventoryAdapter(EntityPlayer player, List<MEGridResolver.ResolvedGrid> meGrids) {
        this.player = player;
        this.meGrids = meGrids;
    }

    public static ItemStack createStack(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        if (key.type() == UpgradeTransactionEngine.TargetItemType.CABLE) {
            return UniversalCables.stack(key.tier(), amount);
        }
        return new ItemStack(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, amount, key.tier().ordinal());
    }

    private static boolean matches(ItemStack stack, UpgradeTransactionEngine.UpgradeItemKey key) {
        if (stack == null || stack.stackSize <= 0) return false;
        if (stack.hasTagCompound() && !stack.getTagCompound().hasNoTags()) return false;
        if (key.type() == UpgradeTransactionEngine.TargetItemType.CABLE) {
            return stack.getItem() == Item.getItemFromBlock(GregTechAPI.sBlockMachines)
                && stack.getItemDamage() == UniversalCables.id(key.tier(), UniversalCables.STANDARD);
        }
        return stack.getItem() == Item.getItemFromBlock(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER)
            && stack.getItemDamage() == key.tier().ordinal();
    }

    @Override
    public int countInventory(UpgradeTransactionEngine.UpgradeItemKey key) {
        int total = 0;
        ItemStack[] main = player.inventory.mainInventory;
        if (main == null) return 0;
        for (ItemStack stack : main) {
            if (matches(stack, key)) {
                total += stack.stackSize;
            }
        }
        return total;
    }

    @Override
    public int extractFromInventory(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        if (amount <= 0) return 0;
        int remaining = amount;
        ItemStack[] main = player.inventory.mainInventory;
        if (main == null) return 0;
        for (int i = 0; i < main.length && remaining > 0; i++) {
            ItemStack stack = main[i];
            if (!matches(stack, key)) continue;
            int take = Math.min(remaining, stack.stackSize);
            stack.stackSize -= take;
            if (stack.stackSize <= 0) {
                main[i] = null;
            }
            remaining -= take;
        }
        return amount - remaining;
    }

    @Override
    public int insertToInventory(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        if (amount <= 0) return 0;
        int remaining = amount;
        ItemStack probe = createStack(key, 1);
        int maxStack = Math.max(1, probe.getMaxStackSize());
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            ItemStack toAdd = createStack(key, batch);
            player.inventory.addItemStackToInventory(toAdd);
            int inserted = batch - toAdd.stackSize;
            remaining -= inserted;
            if (inserted <= 0) {
                break;
            }
        }
        return amount - remaining;
    }

    @Override
    public int simulateExtractFromMe(UpgradeTransactionEngine.UpgradeItemKey key, int maxAmount) {
        if (maxAmount <= 0 || meGrids.isEmpty()) return 0;
        int remaining = maxAmount;
        ItemStack template = createStack(key, 1);
        for (MEGridResolver.ResolvedGrid grid : meGrids) {
            if (!grid.canExtract || remaining <= 0) continue;
            IAEItemStack req = AEApi.instance().storage().createItemStack(template);
            if (req == null) continue;
            req.setStackSize(remaining);
            IAEItemStack sim = grid.itemMonitor.extractItems(req, Actionable.SIMULATE, grid.actionSource);
            if (sim != null && sim.getStackSize() > 0) {
                int got = (int) Math.min(remaining, sim.getStackSize());
                remaining -= got;
            }
        }
        return maxAmount - remaining;
    }

    @Override
    public List<MeExtractionRecord> extractFromMe(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        List<MeExtractionRecord> records = new ArrayList<>();
        if (amount <= 0 || meGrids.isEmpty()) return records;
        int remaining = amount;
        ItemStack template = createStack(key, 1);
        for (int i = 0; i < meGrids.size() && remaining > 0; i++) {
            MEGridResolver.ResolvedGrid grid = meGrids.get(i);
            if (!grid.canExtract) continue;
            IAEItemStack req = AEApi.instance().storage().createItemStack(template);
            if (req == null) continue;
            req.setStackSize(remaining);
            IAEItemStack extracted = AEApi.instance().storage()
                .poweredExtraction(grid.energyGrid, grid.itemMonitor, req, grid.actionSource);
            if (extracted != null && extracted.getStackSize() > 0) {
                int got = (int) Math.min(remaining, extracted.getStackSize());
                records.add(new MeExtractionRecord(i, got));
                remaining -= got;
            }
        }
        return records;
    }

    @Override
    public int rollbackMe(UpgradeTransactionEngine.UpgradeItemKey key, List<MeExtractionRecord> records) {
        if (records == null || records.isEmpty()) return 0;
        int totalReturned = 0;
        ItemStack template = createStack(key, 1);
        for (MeExtractionRecord record : records) {
            if (record.extractedCount() <= 0 || record.sourceIndex() < 0 || record.sourceIndex() >= meGrids.size()) {
                continue;
            }
            MEGridResolver.ResolvedGrid grid = meGrids.get(record.sourceIndex());
            if (!grid.canInject) continue;
            IAEItemStack toInsert = AEApi.instance().storage().createItemStack(template);
            if (toInsert == null) continue;
            toInsert.setStackSize(record.extractedCount());
            IAEItemStack leftover = AEApi.instance().storage()
                .poweredInsert(grid.energyGrid, grid.itemMonitor, toInsert, grid.actionSource);
            long rem = leftover == null ? 0L : Math.max(0L, leftover.getStackSize());
            totalReturned += (int) Math.max(0L, record.extractedCount() - rem);
        }
        return totalReturned;
    }

    @Override
    public int insertToMe(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        if (amount <= 0 || meGrids.isEmpty()) return 0;
        int remaining = amount;
        ItemStack template = createStack(key, 1);
        for (MEGridResolver.ResolvedGrid grid : meGrids) {
            if (!grid.canInject || remaining <= 0) continue;
            IAEItemStack toInsert = AEApi.instance().storage().createItemStack(template);
            if (toInsert == null) continue;
            toInsert.setStackSize(remaining);
            IAEItemStack leftover = AEApi.instance().storage()
                .poweredInsert(grid.energyGrid, grid.itemMonitor, toInsert, grid.actionSource);
            long rem = leftover == null ? 0L : Math.max(0L, leftover.getStackSize());
            int inserted = (int) Math.max(0L, remaining - rem);
            remaining -= inserted;
        }
        return amount - remaining;
    }

    @Override
    public void dropAtPlayer(UpgradeTransactionEngine.UpgradeItemKey key, int amount) {
        if (amount <= 0) return;
        int remaining = amount;
        ItemStack probe = createStack(key, 1);
        int maxStack = Math.max(1, probe.getMaxStackSize());
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            player.dropPlayerItemWithRandomChoice(createStack(key, batch), false);
            remaining -= batch;
        }
    }

    @Override
    public void syncInventory() {
        player.inventoryContainer.detectAndSendChanges();
    }
}
