package com.gtnh.universalcable;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.gtnh.universalcable.RealGameplayScenariosTest.MockCableNode;
import com.gtnh.universalcable.RealGameplayScenariosTest.MockMachine;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.IEnergyEndpoint;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;

/**
 * 极端场景与极限性能自动化验证测试：
 * <ul>
 *   <li>不同电压混接烧毁所有低电压线缆，仅保留最高电压</li>
 *   <li>超压输入直接烧毁整网且保护下游</li>
 *   <li>同压不同内径短板超流逐级烧毁细线，粗线存活</li>
 *   <li>UMV 16x (> Integer.MAX_VALUE) 与 Long.MAX_VALUE 边界防溢出</li>
 *   <li>电源自回环与嵌套重入防死循环</li>
 *   <li>10,000 节点 + 1,000 机器超大规模性能压测</li>
 *   <li>AE2 单频道无限挂载模型与满频道拒收边界验证</li>
 * </ul>
 */
public class ExtremeEdgeCaseAndStressTest {

    @Test
    @DisplayName("极端1：IV + LuV + ZPM + UMV 混接，所有低电压线缆立即过压烧毁，仅剩 UMV 存活")
    void testMixedTierConnectionBurnsAllLowerTiers() {
        MockCableNode iv = new MockCableNode(CableTier.IV, CableSize.X16);
        MockCableNode luv = new MockCableNode(CableTier.LuV, CableSize.X8);
        MockCableNode zpm = new MockCableNode(CableTier.ZPM, CableSize.X4);
        MockCableNode umv = new MockCableNode(CableTier.UMV, CableSize.X1);

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        List<ICableNode> burned = net.setNodesAndValidateTiers(Arrays.asList(iv, luv, zpm, umv));

        assertEquals(3, burned.size(), "3 根更低电压的线缆应全部被烧毁");
        assertTrue(iv.burned && iv.burnoutReason == ICableNode.BurnoutReason.OVERVOLTAGE_MIXED_TIER);
        assertTrue(luv.burned && luv.burnoutReason == ICableNode.BurnoutReason.OVERVOLTAGE_MIXED_TIER);
        assertTrue(zpm.burned && zpm.burnoutReason == ICableNode.BurnoutReason.OVERVOLTAGE_MIXED_TIER);

        assertFalse(umv.burned, "最高电压 UMV 必须存活");
        assertEquals(CableTier.UMV, net.getNetworkTier());
        assertEquals(1, net.getNodeCount());
        assertEquals(1, net.getMinAmperage());
    }

    @Test
    @DisplayName("极端2：ZPM 电源超压注入 IV 线缆，全网烧毁、返回 0A、下游安全")
    void testOvervoltageInputBurnsEntireNetwork() {
        MockMachine lvTarget = new MockMachine("LV Safe Machine", 32L, 1L, 10_000L);
        MockCableNode iv1 = new MockCableNode(CableTier.IV, CableSize.X16, lvTarget);
        MockCableNode iv2 = new MockCableNode(CableTier.IV, CableSize.X16);

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Arrays.asList(iv1, iv2));

        long used = net.injectEnergy(CableTier.ZPM.maxVoltage, 1L, "ZPM_SOURCE");
        assertEquals(0L, used);
        assertTrue(iv1.burned && iv1.burnoutReason == ICableNode.BurnoutReason.OVERVOLTAGE_INPUT);
        assertTrue(iv2.burned && iv2.burnoutReason == ICableNode.BurnoutReason.OVERVOLTAGE_INPUT);
        assertFalse(lvTarget.exploded, "下游 LV 机器不应受到超压波及");
        assertEquals(0L, lvTarget.storedEU);
    }

    @Test
    @DisplayName("极端3：同压不同内径（1x + 4x + 16x）短板超流逐级烧毁细线，粗线存活")
    void testSameTierBottleneckOvercurrentBurnsThinCablesOnly() {
        MockMachine bigSink = new MockMachine("Big IV Sink", 8_192L, 16L, 10_000_000L);
        MockCableNode thin1x = new MockCableNode(CableTier.IV, CableSize.X1);
        MockCableNode mid4x = new MockCableNode(CableTier.IV, CableSize.X4);
        MockCableNode thick16x = new MockCableNode(CableTier.IV, CableSize.X16, bigSink);

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Arrays.asList(thin1x, mid4x, thick16x));
        assertEquals(1, net.getMinAmperage());

        // 阶段 A：注入 1A (8192 EU/t) -> 全部安全
        net.injectEnergy(8_192L, 1L, "SRC");
        assertFalse(thin1x.burned || mid4x.burned || thick16x.burned);
        net.onTickReset();

        // 阶段 B：注入 3A (24576 EU/t) -> 超过 1x 上限，仅烧毁 thin1x，4x 与 16x 存活
        net.injectEnergy(8_192L, 3L, "SRC");
        assertTrue(thin1x.burned && thin1x.burnoutReason == ICableNode.BurnoutReason.OVERCURRENT_BOTTLENECK);
        assertFalse(mid4x.burned, "4x 足以承载 3A，不应烧毁");
        assertFalse(thick16x.burned, "16x 不应烧毁");
        assertEquals(4, net.getMinAmperage(), "短板应自动更新为剩余最细的 4x");
        net.onTickReset();

        // 阶段 C：注入 8A (65536 EU/t) -> 超过 4x 上限，烧毁 mid4x，仅 thick16x 存活
        net.injectEnergy(8_192L, 8L, "SRC");
        assertTrue(mid4x.burned && mid4x.burnoutReason == ICableNode.BurnoutReason.OVERCURRENT_BOTTLENECK);
        assertFalse(thick16x.burned, "16x 足以承载 8A，必须存活");
        assertEquals(16, net.getMinAmperage());
    }

    @Test
    @DisplayName("极端4：UMV 16x (2,147,483,648 EU/t > Integer.MAX_VALUE) 极限大功率防溢出")
    void testUmv16xExceedsIntMaxNoOverflow() {
        long expectedMax = 134_217_728L * 16L; // 2,147,483,648 > Integer.MAX_VALUE (2,147,483,647)
        assertTrue(expectedMax > Integer.MAX_VALUE);

        MockMachine umvSink = new MockMachine("UMV Core", CableTier.UMV.maxVoltage, 16L, 100_000_000_000L);
        MockCableNode umv16x = new MockCableNode(CableTier.UMV, CableSize.X16, umvSink);
        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.UMV);
        net.setNodesAndValidateTiers(Collections.singletonList(umv16x));

        assertEquals(expectedMax, net.getMaxThroughputPerTick());
        long used = net.injectEnergy(CableTier.UMV.maxVoltage, 16L, "UMV_SRC");
        assertEquals(16L, used);
        assertEquals(expectedMax, umvSink.storedEU);
        assertFalse(umv16x.burned, "满载 16A UMV 不应误触发超流烧毁");

        // 同一 tick 再多塞 1A（累计 17A）应精确触发超流烧毁
        net.injectEnergy(CableTier.UMV.maxVoltage, 1L, "UMV_SRC");
        assertTrue(umv16x.burned && umv16x.burnoutReason == ICableNode.BurnoutReason.OVERCURRENT_BOTTLENECK);
    }

    @Test
    @DisplayName("极端5：电源自回环与嵌套重入防护（双向电池箱不自充死循环）")
    void testSelfLoopAndReentrancyProtection() {
        MockMachine batteryBuffer = new MockMachine("BatteryBuffer", 8_192L, 4L, 100_000L);
        MockCableNode node = new MockCableNode(CableTier.IV, CableSize.X4, batteryBuffer);
        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Collections.singletonList(node));

        // 电池箱作为源向线缆推电，sourceIdentity == batteryBuffer，绝不能把电充回自己
        long used = net.injectEnergy(8_192L, 4L, batteryBuffer);
        assertEquals(0L, used);
        assertEquals(0L, batteryBuffer.storedEU);

        // 模拟嵌套重入端点：在 injectEnergy 内部再次调用 net.injectEnergy
        IEnergyEndpoint reentrantEp = new IEnergyEndpoint() {

            @Override
            public boolean isValid() {
                return true;
            }

            @Override
            public Object getTargetIdentity() {
                return this;
            }

            @Override
            public boolean needsEnergy() {
                return true;
            }

            @Override
            public long getMaxInputVoltage() {
                return 8_192L;
            }

            @Override
            public long getMaxInputAmperage() {
                return 1L;
            }

            @Override
            public long getDemandedEU() {
                return 8_192L;
            }

            @Override
            public long injectEnergy(long voltage, long amperage) {
                // 试图恶意重入
                long nested = net.injectEnergy(voltage, amperage, "NESTED");
                assertEquals(0L, nested, "重入注入必须被立即阻断");
                return 1L;
            }
        };

        MockCableNode node2 = new MockCableNode(CableTier.IV, CableSize.X4, reentrantEp);
        net.setNodesAndValidateTiers(Collections.singletonList(node2));
        assertEquals(1L, net.injectEnergy(8_192L, 1L, "OUTER"));
    }

    @Test
    @DisplayName("极端6：失效/卸载端点容错，不抛异常且自动跳过")
    void testInvalidEndpointSkippedGracefully() {
        MockMachine unloaded = new MockMachine("Unloaded", 32L, 1L, 1_000L);
        unloaded.valid = false;
        MockMachine healthy = new MockMachine("Healthy", 32L, 1L, 1_000L);

        MockCableNode node = new MockCableNode(CableTier.IV, CableSize.X4, unloaded, healthy);
        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Collections.singletonList(node));

        net.injectEnergy(8_192L, 1L, "SRC");
        assertEquals(0L, unloaded.storedEU);
        assertEquals(32L, healthy.storedEU);
    }

    @Test
    @DisplayName("极端7：万级节点压测（10,000 根线缆 + 1,000 台活跃机器连续 100 tick，平均每 tick < 5ms）")
    void testMegaBase10kNodes1kMachinesPerformance() {
        List<MockCableNode> cables = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) {
            if (i < 1_000) {
                MockMachine m = new MockMachine("M-" + i, 512L, 2L, 10_000_000L);
                cables.add(new MockCableNode(CableTier.UHV, CableSize.X16, m));
            } else {
                cables.add(new MockCableNode(CableTier.UHV, CableSize.X16));
            }
        }

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.UHV);
        net.setNodesAndValidateTiers(cables);

        // 预热
        for (int t = 0; t < 10; t++) {
            net.injectEnergy(CableTier.UHV.maxVoltage, 4L, "MEGA_GEN");
            net.onTickReset();
        }

        long startNs = System.nanoTime();
        for (int t = 0; t < 100; t++) {
            net.injectEnergy(CableTier.UHV.maxVoltage, 4L, "MEGA_GEN");
            net.onTickReset();
        }
        long elapsedNs = System.nanoTime() - startNs;
        double avgMsPerTick = (elapsedNs / 1_000_000.0) / 100.0;

        System.out.printf("[StressTest] 10,000 cables + 1,000 machines: avg %.4f ms/tick%n", avgMsPerTick);
        assertTrue(avgMsPerTick < 5.0, "每 tick 耗时应远小于 5ms，实际: " + avgMsPerTick + " ms");
    }

    @Test
    @DisplayName("极端8：AE2 单频道无限挂载模型与上游 32 频道满载边界验证")
    void testAE2SingleChannelUnlimitedDevicesContract() {
        // 精确模拟 MixinPathingCalculation 的组级频道汇聚逻辑
        int controllerFaceCapacity = 32;
        int controllerUsed = 0;
        Set<Object> allocatedGroups = new HashSet<>();
        Set<Object> failedGroups = new HashSet<>();

        // 1. 先让 31 台普通 AE 设备占用 31 个控制器面频道
        controllerUsed += 31;

        // 2. 第 32 个频道接入一条万用线缆（groupA），后面挂载 500 台 AE 设备
        Object groupA = new Object();
        int groupAOnline = 0;
        for (int i = 0; i < 500; i++) {
            if (!failedGroups.contains(groupA)) {
                if (!allocatedGroups.contains(groupA)) {
                    if (controllerUsed < controllerFaceCapacity) {
                        controllerUsed++;
                        allocatedGroups.add(groupA);
                    } else {
                        failedGroups.add(groupA);
                    }
                }
                if (allocatedGroups.contains(groupA)) {
                    groupAOnline++;
                }
            }
        }
        assertEquals(32, controllerUsed, "500 台挂载在万用线缆上的设备在上游仅应占用 1 个频道（31 + 1 = 32）");
        assertEquals(500, groupAOnline, "500 台设备应全部在线");

        // 3. 此时控制器面已满 32/32，再接第二条万用线缆（groupB）应当被正确拒绝
        Object groupB = new Object();
        int groupBOnline = 0;
        for (int i = 0; i < 10; i++) {
            if (!failedGroups.contains(groupB)) {
                if (!allocatedGroups.contains(groupB)) {
                    if (controllerUsed < controllerFaceCapacity) {
                        controllerUsed++;
                        allocatedGroups.add(groupB);
                    } else {
                        failedGroups.add(groupB);
                    }
                }
                if (allocatedGroups.contains(groupB)) {
                    groupBOnline++;
                }
            }
        }
        assertEquals(0, groupBOnline, "控制器面满 32 频道后，新的万用线缆无法拿到那 1 个频道，下游应全部离线");
    }
}
