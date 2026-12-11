package com.gtnh.universalcable;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.ICableNode;
import com.gtnh.universalcable.network.IEnergyEndpoint;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;

/**
 * 真实游玩场景自动化验收测试：
 * 覆盖 LSC 多级机器自适应供电、能量严格守恒、百机公平轮询、全 8 档规格、跨维度无线一对多。
 */
public class RealGameplayScenariosTest {

    static final class MockMachine implements IEnergyEndpoint {

        final String name;
        final long maxInputVoltage;
        final long maxInputAmperage;
        final long capacity;
        long storedEU;
        boolean exploded = false;
        boolean valid = true;
        long totalReceivedEU = 0L;
        int injectCalls = 0;

        MockMachine(String name, long maxInputVoltage, long maxInputAmperage, long capacity) {
            this.name = name;
            this.maxInputVoltage = maxInputVoltage;
            this.maxInputAmperage = maxInputAmperage;
            this.capacity = capacity;
        }

        @Override
        public boolean isValid() {
            return valid;
        }

        @Override
        public Object getTargetIdentity() {
            return this;
        }

        @Override
        public boolean needsEnergy() {
            return valid && storedEU < capacity;
        }

        @Override
        public long getMaxInputVoltage() {
            return maxInputVoltage;
        }

        @Override
        public long getMaxInputAmperage() {
            return maxInputAmperage;
        }

        @Override
        public long getDemandedEU() {
            return Math.max(0L, capacity - storedEU);
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            injectCalls++;
            if (voltage > maxInputVoltage) {
                exploded = true;
                return 0L;
            }
            long canTakeAmps = Math.min(amperage, maxInputAmperage);
            long acceptedAmps = 0L;
            for (long i = 0; i < canTakeAmps; i++) {
                if (storedEU >= capacity) break;
                storedEU = Math.min(capacity, storedEU + voltage);
                totalReceivedEU += voltage;
                acceptedAmps++;
            }
            return acceptedAmps;
        }
    }

    static final class MockCableNode implements ICableNode {

        final CableTier tier;
        final CableSize size;
        final List<IEnergyEndpoint> attachedEndpoints = new ArrayList<>();
        boolean burned = false;
        BurnoutReason burnoutReason = null;

        MockCableNode(CableTier tier, CableSize size, IEnergyEndpoint... endpoints) {
            this.tier = tier;
            this.size = size;
            this.attachedEndpoints.addAll(Arrays.asList(endpoints));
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
            return !burned;
        }

        @Override
        public void onBurnout(BurnoutReason reason) {
            this.burned = true;
            this.burnoutReason = reason;
        }

        @Override
        public void collectEndpoints(List<IEnergyEndpoint> out) {
            out.addAll(attachedEndpoints);
        }
    }

    @Test
    @DisplayName("场景1：LSC IV 16A 同时驱动 LV/MV/HV/EV/IV 五级机器，自适应变压零爆炸零线损")
    void testLscMultiTierAdaptivePower() {
        MockMachine lvMacerator = new MockMachine("LV Macerator", 32L, 1L, 1_000L);
        MockMachine mvAssembler = new MockMachine("MV Assembler", 128L, 2L, 4_000L);
        MockMachine hvChemReactor = new MockMachine("HV Chemical Reactor", 512L, 2L, 16_000L);
        MockMachine evDistillation = new MockMachine("EV Distillation Tower", 2_048L, 4L, 64_000L);
        MockMachine ivEbf = new MockMachine("IV EBF", 8_192L, 4L, 256_000L);

        MockCableNode trunk = new MockCableNode(
            CableTier.IV,
            CableSize.X16,
            lvMacerator,
            mvAssembler,
            hvChemReactor,
            evDistillation,
            ivEbf);
        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        assertTrue(net.setNodesAndValidateTiers(Collections.singletonList(trunk)).isEmpty());

        // 连续运行 40 tick（LV 1A 充满 1000 EU 需 32 tick），LSC 每 tick 提供 IV 16A
        long totalDrawnFromLsc = 0L;
        for (int tick = 0; tick < 40; tick++) {
            long usedAmps = net.injectEnergy(CableTier.IV.maxVoltage, 16L, "LSC_DYNAMO");
            totalDrawnFromLsc += usedAmps * CableTier.IV.maxVoltage;
            net.onTickReset();
        }

        assertFalse(trunk.burned, "正常负载下 IV 16x 线缆不应烧毁");
        for (MockMachine m : Arrays.asList(lvMacerator, mvAssembler, hvChemReactor, evDistillation, ivEbf)) {
            assertFalse(m.exploded, m.name + " 不应超压爆炸");
            assertEquals(m.capacity, m.storedEU, m.name + " 应当被充满");
        }

        long totalDelivered = lvMacerator.totalReceivedEU + mvAssembler.totalReceivedEU
            + hvChemReactor.totalReceivedEU + evDistillation.totalReceivedEU + ivEbf.totalReceivedEU;
        assertEquals(totalDrawnFromLsc, totalDelivered + net.getResidualEU(), "总能量必须严格守恒（0线损、不刷电）");
    }

    @Test
    @DisplayName("场景2：零头电量微余量守恒（IV 1A 持续给微量需求的 LV 机器供电，不重复多扣源端电流）")
    void testResidualEnergyExactConservation() {
        MockMachine lv1 = new MockMachine("LV-1", 32L, 1L, 320L);
        MockCableNode node = new MockCableNode(CableTier.IV, CableSize.X1, lv1);
        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Collections.singletonList(node));

        // 第 1 tick：LV-1 只需要 32 EU，IV 电源扣 1A (8192 EU)，剩余 8160 EU 留在微余量
        long ampsTick1 = net.injectEnergy(8_192L, 1L, "SOURCE");
        assertEquals(1L, ampsTick1);
        assertEquals(32L, lv1.storedEU);
        assertEquals(8_160L, net.getResidualEU());
        net.onTickReset();

        // 接下来 9 tick，每次再充 32 EU，应当全部从微余量支出，电源扣取 0A
        for (int t = 0; t < 9; t++) {
            long usedAmps = net.injectEnergy(8_192L, 1L, "SOURCE");
            assertEquals(0L, usedAmps, "微余量充足时不应再次向电源扣电");
            net.onTickReset();
        }
        assertEquals(320L, lv1.storedEU);
        assertEquals(8_192L - 320L, net.getResidualEU());
    }

    @Test
    @DisplayName("场景3：百台机器供不应求时轮询公平分配，无饥饿机器")
    void testFairRoundRobinAcross100Machines() {
        List<MockMachine> machines = new ArrayList<>();
        MockCableNode node = new MockCableNode(CableTier.IV, CableSize.X4);
        for (int i = 0; i < 100; i++) {
            MockMachine m = new MockMachine("HV-" + i, 512L, 1L, 100_000L);
            machines.add(m);
            node.attachedEndpoints.add(m);
        }

        UniversalEnergyNetwork net = new UniversalEnergyNetwork(CableTier.IV);
        net.setNodesAndValidateTiers(Collections.singletonList(node));

        // 每 tick 只注入 1A IV (8192 EU = 16 台 HV 机器 1A)，跑 50 tick
        for (int t = 0; t < 50; t++) {
            net.injectEnergy(8_192L, 1L, "SOURCE");
            net.onTickReset();
        }

        for (MockMachine m : machines) {
            assertFalse(m.exploded);
            assertTrue(m.storedEU > 0, m.name + " 不应饿死");
        }
    }

    @Test
    @DisplayName("场景4：无线网络跨维度一对多供电及动态热插拔节点")
    void testWirelessCrossDimensionHotSwap() {
        MockMachine overworldEbf = new MockMachine("Overworld EBF", 8_192L, 2L, 100_000L);
        MockMachine netherMiner = new MockMachine("Nether Miner", 512L, 2L, 20_000L);
        MockMachine endStargate = new MockMachine("End Machine", 32_768L, 1L, 100_000L);

        MockCableNode txPower = new MockCableNode(CableTier.LuV, CableSize.X16);
        MockCableNode rxOverworld = new MockCableNode(CableTier.LuV, CableSize.X16, overworldEbf);
        MockCableNode rxNether = new MockCableNode(CableTier.LuV, CableSize.X16, netherMiner);
        MockCableNode rxEnd = new MockCableNode(CableTier.LuV, CableSize.X16, endStargate);

        UniversalEnergyNetwork wirelessNet = new UniversalEnergyNetwork(CableTier.LuV);
        wirelessNet.setNodesAndValidateTiers(Arrays.asList(txPower, rxOverworld, rxNether));

        wirelessNet.injectEnergy(CableTier.LuV.maxVoltage, 4L, "LUV_GEN");
        assertTrue(overworldEbf.storedEU > 0);
        assertTrue(netherMiner.storedEU > 0);
        assertEquals(0L, endStargate.storedEU);
        wirelessNet.onTickReset();

        // 动态热加入末地节点
        wirelessNet.addNodeAndValidate(rxEnd);
        wirelessNet.injectEnergy(CableTier.LuV.maxVoltage, 4L, "LUV_GEN");
        assertTrue(endStargate.storedEU > 0, "新加入的末地无线节点应立即通电");
        assertFalse(overworldEbf.exploded || netherMiner.exploded || endStargate.exploded);
    }

    @Test
    @DisplayName("场景5：全 8 档电压（IV ~ UMV）与 5 种内径元数据和功率表完整正确")
    void testAll8TiersAnd5SizesMetadata() {
        assertEquals(8, CableTier.VALUES.length);
        assertEquals(5, CableSize.VALUES.length);
        assertEquals(8_192L, CableTier.IV.maxVoltage);
        assertEquals(134_217_728L, CableTier.UMV.maxVoltage);

        for (CableTier tier : CableTier.VALUES) {
            for (CableSize size : CableSize.VALUES) {
                int meta = CableSize.toMeta(tier, size);
                assertEquals(tier, CableTier.fromMeta(meta));
                assertEquals(size, CableSize.fromMeta(meta));
                assertTrue(tier.maxVoltage * (long) size.amperage > 0L);
            }
        }
    }
}
