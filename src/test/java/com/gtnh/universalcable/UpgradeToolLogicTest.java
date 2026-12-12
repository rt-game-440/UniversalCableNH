package com.gtnh.universalcable;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.upgrade.InventoryAdapter;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine.Status;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine.TargetItemType;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine.TransactionResult;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine.UpgradeItemKey;
import com.gtnh.universalcable.wireless.WirelessChannelInfo;

/**
 * 万用升级工具自动化单元测试：
 * 覆盖生存/创造资源事务、背包+ME 扣除与返还溢出链、并发失败回滚、电网带电零中断热升级、
 * 以及无线未加载节点状态机与 NBT 持久化兼容性。
 */
public class UpgradeToolLogicTest {

    /** 可控内存模拟器，用于精确验证背包、多 ME 网络、容量上限、并发波动与掉落行为。 */
    static final class FakeStorageAdapter implements InventoryAdapter {

        final Map<UpgradeItemKey, Integer> inv = new HashMap<>();
        final List<Map<UpgradeItemKey, Integer>> meNetworks = new ArrayList<>();
        final List<Integer> meFreeCapacity = new ArrayList<>();
        final Map<UpgradeItemKey, Integer> dropped = new HashMap<>();

        int invFreeCapacity = Integer.MAX_VALUE;
        int meExtractCalls = 0;
        int syncCalls = 0;
        /** 若 >= 0，则实际从 ME 提取时人为截断至该上限，用于模拟并发抽走物品场景。 */
        int concurrentMeExtractCap = -1;

        FakeStorageAdapter addMeNetwork(int freeCap) {
            meNetworks.add(new HashMap<>());
            meFreeCapacity.add(freeCap);
            return this;
        }

        void putInv(UpgradeItemKey key, int count) {
            inv.merge(key, count, Integer::sum);
        }

        void putMe(int idx, UpgradeItemKey key, int count) {
            meNetworks.get(idx).merge(key, count, Integer::sum);
        }

        int invCount(UpgradeItemKey key) {
            return inv.getOrDefault(key, 0);
        }

        int meCount(int idx, UpgradeItemKey key) {
            return meNetworks.get(idx).getOrDefault(key, 0);
        }

        int droppedCount(UpgradeItemKey key) {
            return dropped.getOrDefault(key, 0);
        }

        @Override
        public int countInventory(UpgradeItemKey key) {
            return invCount(key);
        }

        @Override
        public int extractFromInventory(UpgradeItemKey key, int amount) {
            int have = invCount(key);
            int take = Math.min(have, amount);
            inv.put(key, have - take);
            return take;
        }

        @Override
        public int insertToInventory(UpgradeItemKey key, int amount) {
            int put = Math.min(invFreeCapacity, amount);
            inv.merge(key, put, Integer::sum);
            if (invFreeCapacity != Integer.MAX_VALUE) {
                invFreeCapacity -= put;
            }
            return put;
        }

        @Override
        public int simulateExtractFromMe(UpgradeItemKey key, int maxAmount) {
            int rem = maxAmount;
            for (Map<UpgradeItemKey, Integer> net : meNetworks) {
                if (rem <= 0) break;
                int have = net.getOrDefault(key, 0);
                rem -= Math.min(rem, have);
            }
            return maxAmount - rem;
        }

        @Override
        public List<MeExtractionRecord> extractFromMe(UpgradeItemKey key, int amount) {
            meExtractCalls++;
            List<MeExtractionRecord> records = new ArrayList<>();
            int rem = concurrentMeExtractCap >= 0 ? Math.min(amount, concurrentMeExtractCap) : amount;
            for (int i = 0; i < meNetworks.size() && rem > 0; i++) {
                Map<UpgradeItemKey, Integer> net = meNetworks.get(i);
                int have = net.getOrDefault(key, 0);
                int take = Math.min(rem, have);
                if (take > 0) {
                    net.put(key, have - take);
                    records.add(new MeExtractionRecord(i, take));
                    rem -= take;
                }
            }
            return records;
        }

        @Override
        public int rollbackMe(UpgradeItemKey key, List<MeExtractionRecord> records) {
            int returned = 0;
            for (MeExtractionRecord r : records) {
                meNetworks.get(r.sourceIndex()).merge(key, r.extractedCount(), Integer::sum);
                returned += r.extractedCount();
            }
            return returned;
        }

        @Override
        public int insertToMe(UpgradeItemKey key, int amount) {
            int rem = amount;
            for (int i = 0; i < meNetworks.size() && rem > 0; i++) {
                int cap = meFreeCapacity.get(i);
                int put = Math.min(cap, rem);
                if (put > 0) {
                    meNetworks.get(i).merge(key, put, Integer::sum);
                    if (cap != Integer.MAX_VALUE) {
                        meFreeCapacity.set(i, cap - put);
                    }
                    rem -= put;
                }
            }
            return amount - rem;
        }

        @Override
        public void dropAtPlayer(UpgradeItemKey key, int amount) {
            dropped.merge(key, amount, Integer::sum);
        }

        @Override
        public void syncInventory() {
            syncCalls++;
        }
    }

    @Test
    @DisplayName("生存模式：背包充足（100 IV -> 100 LuV），优先消耗背包并返还全部 IV，ME 零访问")
    void testSurvivalInventorySufficient() {
        FakeStorageAdapter storage = new FakeStorageAdapter().addMeNetwork(1000);
        UpgradeItemKey ivCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.IV);
        UpgradeItemKey luvCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.LuV);
        storage.putInv(luvCable, 120);
        storage.putMe(0, luvCable, 500);

        AtomicInteger swapCount = new AtomicInteger();
        TransactionResult res = UpgradeTransactionEngine.execute(
            false,
            luvCable,
            Collections.singletonMap(CableTier.IV, 100),
            storage,
            swapCount::incrementAndGet);

        assertEquals(Status.SUCCESS, res.status());
        assertEquals(1, swapCount.get());
        assertEquals(100, res.takenFromInventory());
        assertEquals(0, res.takenFromMe());
        assertEquals(100, res.returnedToInventory());
        assertEquals(0, res.returnedToMe());
        assertEquals(0, res.dropped());
        assertEquals(0, storage.meExtractCalls, "背包足够时不应从 ME 提取");
        assertEquals(20, storage.invCount(luvCable));
        assertEquals(100, storage.invCount(ivCable));
        assertEquals(500, storage.meCount(0, luvCable));
        assertEquals(1, storage.syncCalls);
    }

    @Test
    @DisplayName("生存模式：背包不足时从多个 ME 网络顺次补齐，返还溢出按 背包 -> ME -> 掉落 严格守恒")
    void testSurvivalFallbackToMeAndOverflowReturn() {
        FakeStorageAdapter storage = new FakeStorageAdapter()
            .addMeNetwork(30) // ME#0 返还容量 30
            .addMeNetwork(10); // ME#1 返还容量 10
        storage.invFreeCapacity = 45; // 背包返还容量 45（合计可容纳 85，剩余 15 应掉落）

        UpgradeItemKey ivCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.IV);
        UpgradeItemKey luvCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.LuV);
        storage.putInv(luvCable, 25);
        storage.putMe(0, luvCable, 40);
        storage.putMe(1, luvCable, 50);

        AtomicInteger swapCount = new AtomicInteger();
        TransactionResult res = UpgradeTransactionEngine.execute(
            false,
            luvCable,
            Collections.singletonMap(CableTier.IV, 100),
            storage,
            swapCount::incrementAndGet);

        assertEquals(Status.SUCCESS, res.status());
        assertEquals(1, swapCount.get());
        assertEquals(25, res.takenFromInventory());
        assertEquals(75, res.takenFromMe());
        assertEquals(0, storage.invCount(luvCable));
        assertEquals(0, storage.meCount(0, luvCable));
        assertEquals(15, storage.meCount(1, luvCable));

        // 返还 100 个 IV：45 进背包 + 30 进 ME#0 + 10 进 ME#1 + 15 掉落
        assertEquals(45, res.returnedToInventory());
        assertEquals(40, res.returnedToMe());
        assertEquals(15, res.dropped());
        assertEquals(45, storage.invCount(ivCable));
        assertEquals(30, storage.meCount(0, ivCable));
        assertEquals(10, storage.meCount(1, ivCable));
        assertEquals(15, storage.droppedCount(ivCable));
    }

    @Test
    @DisplayName("生存模式：背包与 ME 合计不足时精确报错缺口，不扣任何物品、不触发升级")
    void testSurvivalInsufficientMaterialsCancelsCleanly() {
        FakeStorageAdapter storage = new FakeStorageAdapter().addMeNetwork(1000);
        UpgradeItemKey luvCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.LuV);
        storage.putInv(luvCable, 20);
        storage.putMe(0, luvCable, 38);

        AtomicInteger swapCount = new AtomicInteger();
        TransactionResult res = UpgradeTransactionEngine.execute(
            false,
            luvCable,
            Collections.singletonMap(CableTier.IV, 100),
            storage,
            swapCount::incrementAndGet);

        assertEquals(Status.INSUFFICIENT_MATERIALS, res.status());
        assertEquals(42, res.missing());
        assertEquals(0, swapCount.get(), "材料不足时绝对不可执行升级");
        assertEquals(20, storage.invCount(luvCable), "背包物品不得被改动");
        assertEquals(38, storage.meCount(0, luvCable), "ME 网络物品不得被改动");
    }

    @Test
    @DisplayName("生存模式：并发变动导致实际 ME 提取量不足时完整回滚背包与 ME 物品并中止升级")
    void testConcurrentMeExtractionFailureRollsBackAtomically() {
        FakeStorageAdapter storage = new FakeStorageAdapter().addMeNetwork(1000);
        UpgradeItemKey zpmTrans = new UpgradeItemKey(TargetItemType.WIRELESS_TRANSCEIVER, CableTier.ZPM);
        storage.putInv(zpmTrans, 4);
        storage.putMe(0, zpmTrans, 10);
        storage.concurrentMeExtractCap = 3; // 模拟预检有 10 个，实际提取瞬间只抽到 3 个（总计 7 < 10）

        AtomicInteger swapCount = new AtomicInteger();
        TransactionResult res = UpgradeTransactionEngine.execute(
            false,
            zpmTrans,
            Collections.singletonMap(CableTier.LuV, 10),
            storage,
            swapCount::incrementAndGet);

        assertEquals(Status.CONCURRENT_EXTRACT_FAILED, res.status());
        assertEquals(3, res.missing());
        assertEquals(0, swapCount.get());
        assertEquals(4, storage.invCount(zpmTrans), "背包扣出的 4 个必须完整回滚");
        assertEquals(10, storage.meCount(0, zpmTrans), "ME 扣出的 3 个必须完整回滚");
    }

    @Test
    @DisplayName("创造模式与降级、混合旧等级返还测试")
    void testCreativeModeAndDowngradeWithMixedReturns() {
        FakeStorageAdapter storage = new FakeStorageAdapter();
        UpgradeItemKey ivCable = new UpgradeItemKey(TargetItemType.CABLE, CableTier.IV);
        AtomicInteger swapCount = new AtomicInteger();

        // 创造模式：空背包直接升级
        TransactionResult creativeRes = UpgradeTransactionEngine.execute(
            true,
            ivCable,
            Collections.singletonMap(CableTier.LuV, 50),
            storage,
            swapCount::incrementAndGet);
        assertEquals(Status.SUCCESS, creativeRes.status());
        assertEquals(1, swapCount.get());
        assertEquals(0, creativeRes.takenFromInventory());
        assertEquals(0, creativeRes.returnedToInventory());

        // 生存模式降级（LuV + ZPM 混合节点全部切回 IV）：按各自旧等级精准返还
        storage.putInv(ivCable, 12);
        EnumMap<CableTier, Integer> oldMap = new EnumMap<>(CableTier.class);
        oldMap.put(CableTier.LuV, 7);
        oldMap.put(CableTier.ZPM, 5);
        oldMap.put(CableTier.IV, 3); // 已处于目标等级的应自动跳过不扣不返

        TransactionResult downgradeRes = UpgradeTransactionEngine.execute(
            false,
            ivCable,
            oldMap,
            storage,
            swapCount::incrementAndGet);
        assertEquals(Status.SUCCESS, downgradeRes.status());
        assertEquals(12, downgradeRes.required());
        assertEquals(0, storage.invCount(ivCable));
        assertEquals(7, storage.invCount(new UpgradeItemKey(TargetItemType.CABLE, CableTier.LuV)));
        assertEquals(5, storage.invCount(new UpgradeItemKey(TargetItemType.CABLE, CableTier.ZPM)));
    }

    @Test
    @DisplayName("电网零中断原子热升级：保留残余 EU、零烧毁，升级后立即承受更高等级电压输入")
    void testEnergyNetworkAtomicHotSwapPreservesResidualAndRaisesMaxVoltage() {
        RealGameplayScenariosTest.MockMachine lvMachine = new RealGameplayScenariosTest.MockMachine("LV", 32L, 4L, 1_000_000L);
        RealGameplayScenariosTest.MockCableNode oldNode1 = new RealGameplayScenariosTest.MockCableNode(CableTier.IV, CableSize.X2, lvMachine);
        RealGameplayScenariosTest.MockCableNode oldNode2 = new RealGameplayScenariosTest.MockCableNode(CableTier.IV, CableSize.X2);

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Arrays.asList(oldNode1, oldNode2));

        // 注入 1A IV（8192V），机器最多吃 4*32 = 128 EU，电网必然留下 8064 residualEU
        long usedBefore = net.injectEnergy(8192L, 1L, null);
        assertEquals(1L, usedBefore);
        assertEquals(128L, lvMachine.storedEU);
        assertEquals(8064L, net.getResidualEU());

        // 原地热升级至 LuV（替换全部节点为 LuV 实例）
        RealGameplayScenariosTest.MockCableNode newNode1 = new RealGameplayScenariosTest.MockCableNode(CableTier.LuV, CableSize.X2, lvMachine);
        RealGameplayScenariosTest.MockCableNode newNode2 = new RealGameplayScenariosTest.MockCableNode(CableTier.LuV, CableSize.X2);
        net.atomicReplaceNodesAndTier(Arrays.asList(newNode1, newNode2), CableTier.LuV);

        assertEquals(CableTier.LuV, net.getNetworkTier());
        assertEquals(8064L, net.getResidualEU(), "热升级不得丢失电网残余 EU");
        assertFalse(oldNode1.burned || oldNode2.burned || newNode1.burned || newNode2.burned, "热升级全程不得烧毁任何节点");

        // 升级后立刻可承受 LuV 电压（32768V）输入且不炸机不烧线
        net.onTickReset();
        RealGameplayScenariosTest.MockMachine hvMachine = new RealGameplayScenariosTest.MockMachine("HV", 512L, 64L, 1_000_000L);
        newNode2.attachedEndpoints.add(hvMachine);
        net.markEndpointsDirty();

        long usedAfter = net.injectEnergy(32_768L, 1L, null);
        assertEquals(1L, usedAfter);
        assertFalse(newNode1.burned || newNode2.burned);
        assertFalse(lvMachine.exploded || hvMachine.exploded);
        assertEquals(32_768L, hvMachine.storedEU);

        // 无线电网原地升至 ZPM
        net.atomicUpdateTier(CableTier.ZPM);
        assertEquals(CableTier.ZPM, net.getNetworkTier());
        assertEquals(2, net.getNodeCount());
    }

    @Test
    @DisplayName("无线未加载节点状态机：连续多次升级（IV -> LuV -> ZPM）物品严格守恒，且 NBT 读写向后兼容")
    void testWirelessUnloadedPendingUpgradeStateMachineAndNbt() {
        UUID chId = UUID.randomUUID();
        WirelessChannelInfo info = new WirelessChannelInfo(chId, "MainPower", UUID.randomUUID(), "Steve", false, CableTier.IV);
        WirelessChannelInfo.NodePos onlinePos = new WirelessChannelInfo.NodePos(0, 10, 64, 10);
        WirelessChannelInfo.NodePos unloadedPos = new WirelessChannelInfo.NodePos(-1, 200, 70, -50);

        info.recordNode(onlinePos, CableTier.IV);
        info.recordNode(unloadedPos, CableTier.IV);

        // 第一次升级：IV -> LuV（onlinePos 在线，unloadedPos 未加载）
        Set<WirelessChannelInfo.NodePos> onlineOnly = new HashSet<>(Collections.singletonList(onlinePos));
        info.applyChannelUpgrade(CableTier.LuV, onlineOnly);
        assertEquals(CableTier.LuV, info.tier);
        assertEquals(CableTier.LuV, info.knownNodes.get(onlinePos));
        assertEquals(CableTier.LuV, info.knownNodes.get(unloadedPos));
        assertNull(info.pendingUpgrades.get(onlinePos));
        assertEquals(CableTier.LuV, info.pendingUpgrades.get(unloadedPos));

        // 第二次连续升级：LuV -> ZPM（unloadedPos 仍未加载）
        info.applyChannelUpgrade(CableTier.ZPM, onlineOnly);
        assertEquals(CableTier.ZPM, info.tier);
        assertEquals(CableTier.ZPM, info.knownNodes.get(unloadedPos));
        assertEquals(CableTier.ZPM, info.pendingUpgrades.get(unloadedPos));

        // NBT 持久化与重载验证
        NBTTagCompound saved = info.writeToNBT();
        WirelessChannelInfo restored = WirelessChannelInfo.readFromNBT(saved);
        assertEquals(CableTier.ZPM, restored.tier);
        assertEquals(2, restored.knownNodes.size());
        assertEquals(CableTier.ZPM, restored.pendingUpgrades.get(unloadedPos));

        // 未加载节点终于加载入世 -> 消费 pending，直接原地升为 ZPM
        CableTier consumed = restored.consumePendingUpgrade(unloadedPos);
        assertEquals(CableTier.ZPM, consumed);
        assertNull(restored.consumePendingUpgrade(unloadedPos), "pending 只能消费一次");
        assertEquals(CableTier.ZPM, restored.knownNodes.get(unloadedPos));

        // 向后兼容测试：旧存档 NBT 不包含 knownNodes/pendingUpgrades 字段
        NBTTagCompound legacyTag = new NBTTagCompound();
        legacyTag.setString("id", chId.toString());
        legacyTag.setString("name", "Legacy");
        legacyTag.setBoolean("isPublic", true);
        legacyTag.setInteger("tier", CableTier.UV.ordinal());
        WirelessChannelInfo legacy = WirelessChannelInfo.readFromNBT(legacyTag);
        assertEquals(CableTier.UV, legacy.tier);
        assertTrue(legacy.knownNodes.isEmpty());
        assertTrue(legacy.pendingUpgrades.isEmpty());
    }
}
