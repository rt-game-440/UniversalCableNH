package com.gtnh.universalcable.test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.command.ICommandSender;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;

import appeng.api.AEApi;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.me.GridNode;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IBasicEnergyContainer;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;

/**
 * 真实 GTNH 2.9.x 游戏世界内自动化集成测试引擎（10 项严苛全覆盖）。
 */
public final class FieldTestRunner {

    public static final FieldTestRunner INSTANCE = new FieldTestRunner();
    public static final boolean AUTO_TEST_ENABLED = Boolean.getBoolean("gtnhuniversalcable.autotest");

    private enum Stage {
        IDLE,
        WAIT_WORLD_READY,
        RUN_IMMEDIATE_AND_SETUP_GT,
        WAIT_GT_WARMUP,
        VERIFY_GT_TESTS,
        SETUP_AE2_WIRED_TEST,
        WAIT_AE2_WIRED,
        VERIFY_AE2_WIRED,
        SETUP_WIRELESS_TEST,
        WAIT_WIRELESS,
        VERIFY_WIRELESS_AND_HUB_RECOVERY,
        WAIT_HUB_RECOVERY,
        PARTS,
        REOPEN,
        FINALIZE
    }

    private PartFieldTest parts;
    private int partStep;
    private int reconnectTick;
    private double medianMs;
    public volatile boolean requestRejoin;
    public volatile boolean rejoined;
    private Stage stage = Stage.IDLE;
    private int waitTicks = 0;
    private ICommandSender notifyTarget;
    private boolean autoShutdownAfterRun = false;
    private final List<String> reportLines = new ArrayList<>();
    private int passedCount = 0;
    private int failedCount = 0;
    private volatile boolean finished = false;

    private int ox, oy, oz;

    // T4 & T7 跨 tick 状态（让真实 GT 机器完成首次 tick 激活 mActiveEUInputs）
    private int[] t4EntryPos;
    private int t4PowerTicks = 0;
    private int t9PowerTicks = 0;
    private final List<int[]> t4MachineCoords = new ArrayList<>();
    private int[] t7ThinPos;
    private int[] t7ThickPos;

    // T5 AE2 有线状态
    private final List<int[]> ae2WiredInterfaces = new ArrayList<>();
    private int[] ae2UpstreamRelayPos;
    private int[] ae2CableEntryPos;

    // T9 & T10 无线状态
    private final List<int[]> wirelessAeInterfaces = new ArrayList<>();
    private final List<int[]> wirelessGtMachines = new ArrayList<>();
    private int[] wirelessHubPos;
    private int[] wirelessNodeBPos;
    private int[] wirelessNodeCPos;
    private UUID wirelessChannelId;

    private FieldTestRunner() {}

    public boolean isFinished() {
        return finished;
    }

    public void startAutoTest() {
        if (stage != Stage.IDLE) return;
        this.notifyTarget = null;
        this.autoShutdownAfterRun = true;
        this.finished = false;
        this.reportLines.clear();
        this.passedCount = 0;
        this.failedCount = 0;
        this.stage = Stage.WAIT_WORLD_READY;
        this.waitTicks = 40;
        this.t4PowerTicks = 0;
        this.t9PowerTicks = 0;
        UniversalCableMod.LOG.info("[UC-FieldTest] Scheduled automatic in-world integration test suite.");
    }

    public void startManualTest(ICommandSender sender) {
        this.notifyTarget = sender;
        this.autoShutdownAfterRun = false;
        this.finished = false;
        this.reportLines.clear();
        this.passedCount = 0;
        this.failedCount = 0;
        this.stage = Stage.RUN_IMMEDIATE_AND_SETUP_GT;
        this.waitTicks = 0;
        this.t4PowerTicks = 0;
        this.t9PowerTicks = 0;
        sendChat("[UC-FieldTest] 开始执行 GTNH 2.9.x 真机集成测试...");
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || stage == Stage.IDLE) {
            return;
        }

        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers == null || server.worldServers.length == 0) {
            return;
        }
        WorldServer world = server.worldServers[0];
        if (world == null) return;

        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        switch (stage) {
            case WAIT_WORLD_READY -> {
                ChunkCoordinates sp = world.getSpawnPoint();
                this.ox = sp.posX;
                this.oy = 120;
                this.oz = sp.posZ;
                stage = Stage.RUN_IMMEDIATE_AND_SETUP_GT;
            }
            case RUN_IMMEDIATE_AND_SETUP_GT -> {
                if (oy == 0) {
                    ChunkCoordinates sp = world.getSpawnPoint();
                    this.ox = sp.posX;
                    this.oy = 120;
                    this.oz = sp.posZ;
                }
                safeRun("T1_REG_AND_RECIPES", this::runT1RegistrationAndRecipes);
                safeRun("T2_ZERO_TICK_PERF", () -> runT2ZeroTickAndMegaPlacement(world));
                safeRun("T3_CUTTER_MANUAL_CONN", () -> runT3CutterManualConnection(world));
                safeRun("T6_MIXED_TIER_BURNOUT", () -> runT6MixedTierBurnout(world));
                safeRun("T8_OVERVOLTAGE_INPUT", () -> runT8OvervoltageInputProtection(world));
                safeRun("T4_SETUP", () -> setupT4RealGTMultiTierAdaptivePower(world));
                safeRun("T7_SETUP", () -> setupT7BottleneckOvercurrentBurnout(world));
                waitTicks = 25; // 等待超过 GT BaseMetaTileEntity mTickTimer >= 20 激活周期
                stage = Stage.WAIT_GT_WARMUP;
            }
            case WAIT_GT_WARMUP -> {
                // 在真实服务器 tick 中连续给 T4 注入 10 tick 电能
                TileEntityUniversalCable t4Cable = (TileEntityUniversalCable) world
                    .getTileEntity(t4EntryPos[0], t4EntryPos[1], t4EntryPos[2]);
                if (t4Cable != null) {
                    t4Cable.injectEnergyUnits(ForgeDirection.DOWN, CableTier.IV.maxVoltage, 16L);
                }
                t4PowerTicks++;
                if (t4PowerTicks >= 10) {
                    stage = Stage.VERIFY_GT_TESTS;
                }
            }
            case VERIFY_GT_TESTS -> {
                safeRun("T4_REAL_GT_ADAPTIVE_POWER", () -> verifyT4RealGTMultiTierAdaptivePower(world));
                safeRun("T7_BOTTLENECK_OVERCURRENT", () -> verifyT7BottleneckOvercurrentBurnout(world));
                stage = Stage.SETUP_AE2_WIRED_TEST;
            }
            case SETUP_AE2_WIRED_TEST -> {
                safeRun("T5_SETUP", () -> setupT5RealAE2SingleChannel40Devices(world));
                waitTicks = 60;
                stage = Stage.WAIT_AE2_WIRED;
            }
            case WAIT_AE2_WIRED -> stage = Stage.VERIFY_AE2_WIRED;
            case VERIFY_AE2_WIRED -> {
                safeRun("T5_REAL_AE2_SINGLE_CHANNEL_40_DEVICES", () -> verifyT5RealAE2SingleChannel40Devices(world));
                stage = Stage.SETUP_WIRELESS_TEST;
            }
            case SETUP_WIRELESS_TEST -> {
                safeRun("T9_SETUP", () -> setupT9RealWirelessOneToMany(world));
                waitTicks = 60;
                stage = Stage.WAIT_WIRELESS;
            }
            case WAIT_WIRELESS -> {
                safeRun("T9_POWER_INJECT", () -> {
                    TileEntity hubTe = world.getTileEntity(wirelessHubPos[0], wirelessHubPos[1], wirelessHubPos[2]);
                    if (hubTe instanceof TileEntityWirelessTransceiver wt) {
                        wt.injectEnergyUnits(ForgeDirection.DOWN, CableTier.IV.maxVoltage, 16L);
                    }
                });
                t9PowerTicks++;
                if (t9PowerTicks >= 10) {
                    stage = Stage.VERIFY_WIRELESS_AND_HUB_RECOVERY;
                }
            }
            case VERIFY_WIRELESS_AND_HUB_RECOVERY -> {
                safeRun("T9_REAL_WIRELESS_ONE_TO_MANY", () -> verifyT9RealWirelessOneToMany(world));
                safeRun("T10_SETUP", () -> triggerT10HubDestroyAndRecovery(world));
                waitTicks = 40;
                stage = Stage.WAIT_HUB_RECOVERY;
            }
            case WAIT_HUB_RECOVERY -> {
                safeRun("T10_WIRELESS_HUB_RECOVERY", () -> verifyT10HubRecovery(world));
                parts = new PartFieldTest(world, ox - 12, oy + 15, oz);
                partStep = 0;
                stage = Stage.PARTS;
            }
            case PARTS -> {
                int step = partStep++;
                int failures = failedCount;
                safeRun("T11_PARTS_" + step, () -> runParts(step));
                if (failedCount != failures || partStep > 19) stage = Stage.FINALIZE;
            }
            case REOPEN -> {
                if (rejoined) {
                    parts = new PartFieldTest(world, ox - 12, oy + 15, oz);
                    stage = Stage.PARTS;
                    waitTicks = 100;
                }
            }
            case FINALIZE -> {
                finalizeReport();
                stage = Stage.IDLE;
                finished = true;
            }
            default -> stage = Stage.IDLE;
        }
    }

    private void runParts(int step) {
        waitTicks = 12;
        switch (step) {
            case 0 -> {
                parts.setup();
                parts.wireless(wirelessNodeCPos, true);
                waitTicks = 100;
            }
            case 1 -> {
                parts.channels(true);
                pass("T11_CHANNELS", "40 terminals + 3 parts, relay=2 entry=1 hosted=43");
                parts.angle(false);
                parts.conflicts();
                parts.transfer(63);
                waitTicks = 45;
            }
            case 2 -> {
                parts.verify(63);
                parts.angle(true);
                parts.transfer(1);
                waitTicks = 45;
            }
            case 3 -> {
                parts.verify(64);
                parts.transfer(-1);
            }
            case 4 -> {
                parts.verify(63);
                pass("T12_STORAGE", "63/64/63, lamp off/on/off, GT powered");
                parts.reload();
                waitTicks = 60;
            }
            case 5 -> {
                parts.verify(63);
                parts.disconnect(true);
                waitTicks = 60;
            }
            case 6 -> {
                parts.channels(false);
                parts.disconnect(false);
                waitTicks = 60;
            }
            case 7 -> {
                parts.finish();
                parts.wireless(wirelessNodeCPos, false);
                pass("T15_WIRELESS", "40 wireless terminals active");
                parts.setupBuses();
                parts.setupSecurity();
                waitTicks = 120;
                pass("T13_RELOAD", "NBT, reconnect, wrench");
                if (AUTO_TEST_ENABLED) {
                    if (PartFieldTest.opened) pass("T14_GUI", "crafting terminal opened");
                    else fail("T14_GUI", "terminal GUI missing");
                }
            }
            case 8 -> {
                safeRun("T16_CRAFT", () -> {
                    parts.crafting();
                    pass("T16_CRAFT", "log -> planks, input consumed");
                });
                safeRun("T17_DROPS", () -> {
                    parts.drops();
                    pass("T17_DROPS", "break, overvoltage, overcurrent");
                });
                safeRun("T18_ENCODE", () -> {
                    parts.encode();
                    pass("T18_ENCODE", "pattern written");
                });
                parts.security(true);
                parts.checkBuses();
                pass("T19_BUSES", "gold filtered and transferred, apple retained");
                parts.fillChannels();
                waitTicks = 65;
            }
            case 9 -> {
                parts.releaseChannel();
                waitTicks = 65;
            }
            case 10 -> {
                parts.verifyRestored();
                pass("T20_CAPACITY", "8/8 offline, 7/8 restored");
                if (autoShutdownAfterRun) {
                    PartFieldTest.clientRestored = false;
                    parts = null;
                    rejoined = false;
                    stage = Stage.REOPEN;
                    requestRejoin = true;
                } else stage = Stage.FINALIZE;
            }
            case 11 -> {
                parts.verifyRestored();
                parts.security(false);
                if (!PartFieldTest.clientRestored) throw new AssertionError("client side parts missing on rejoin");
                PartFieldTest.camera = null;
                pass("T24_SECURITY", "owner mount and reload, guest install/wrench denied");
                pass("T21_REJOIN", "save reopened, inventory, pattern, filter, upgrade and threshold restored");
            }
            case 12, 16 -> {
                parts.benchmarkSetup(step == 16);
                waitTicks = 160;
            }
            case 13, 17 -> {
                if (parts.benchmarkOnline() != 40) throw new AssertionError("benchmark not online");
                long[] tickTimes = MinecraftServer.getServer().tickTimeArray.clone();
                java.util.Arrays.sort(tickTimes);
                medianMs = tickTimes[50] / 1_000_000.0;
                parts.benchmarkPower(false);
                waitTicks = 55;
            }
            case 14, 18 -> {
                if (parts.benchmarkOnline() != 0) throw new AssertionError("benchmark not offline");
                reconnectTick = MinecraftServer.getServer().getTickCounter();
                parts.benchmarkPower(true);
                waitTicks = 0;
            }
            case 15, 19 -> {
                int elapsed = MinecraftServer.getServer().getTickCounter() - reconnectTick;
                if (parts.benchmarkOnline() == 40) {
                    pass(step == 15 ? "T22_UNIVERSAL" : "T23_NATIVE",
                        String.format("40 online, whole server median %.3f ms/tick, reconnect %d ticks", medianMs, elapsed));
                } else if (elapsed < 120) {
                    partStep--;
                    waitTicks = 0;
                } else throw new AssertionError("reconnect timeout");
            }
        }
    }

    private void safeRun(String id, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            fail(id, "Exception: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            UniversalCableMod.LOG.error("[UC-FieldTest] Exception in " + id, t);
        }
    }

    private static void ensureChunkLoaded(WorldServer world, int x, int z) {
        world.getChunkProvider().loadChunk(x >> 4, z >> 4);
    }

    // ==================== 10 项真实世界测试 ====================

    private void runT1RegistrationAndRecipes() {
        int cableBlocks = CommonProxy.CABLE_BLOCKS.size();
        boolean hasWireless = CommonProxy.BLOCK_WIRELESS_TRANSCEIVER != null && CommonProxy.ITEM_WIRELESS_LINKER != null;

        int ourRecipes = 0;
        for (GTRecipe recipe : RecipeMaps.assemblerRecipes.getAllRecipes()) {
            if (recipe == null || recipe.mOutputs == null) continue;
            for (ItemStack out : recipe.mOutputs) {
                if (out == null || out.getItem() == null) continue;
                String name = out.getUnlocalizedName();
                if (name != null && (name.contains("universal_cable_") || name.contains("wireless_universal_"))) {
                    ourRecipes++;
                    break;
                }
            }
        }

        if (cableBlocks == 8 && hasWireless && ourRecipes >= 49) {
            pass("T1_REG_AND_RECIPES", "8档40规格线缆 + 8档无线收发器 + 绑定器已注册；GT组装机实测命中 " + ourRecipes + " 条配方");
        } else {
            fail("T1_REG_AND_RECIPES", "cableBlocks=" + cableBlocks + ", hasWireless=" + hasWireless + ", ourRecipes=" + ourRecipes);
        }
    }

    private void runT2ZeroTickAndMegaPlacement(WorldServer world) {
        int baseX = ox - 12, baseY = oy + 20, baseZ = oz - 12;
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        int placed = 0;
        TileEntityUniversalCable prev = null;
        for (int i = 0; i < 500; i++) {
            int x = baseX + (i % 25);
            int z = baseZ + (i / 25);
            ensureChunkLoaded(world, x, z);
            world.setBlock(x, baseY, z, ivBlock, CableSize.X16.ordinal(), 2);
            TileEntity te = world.getTileEntity(x, baseY, z);
            if (te instanceof TileEntityUniversalCable cable) {
                placed++;
                if (prev != null && (i % 25) != 0) {
                    cable.setConnected(ForgeDirection.WEST, true);
                    prev.setConnected(ForgeDirection.EAST, true);
                }
                prev = cable;
            }
        }

        int tickingUniversalTEs = 0;
        for (Object obj : world.loadedTileEntityList) {
            if (obj instanceof TileEntityUniversalCable c && c.canUpdate()) {
                tickingUniversalTEs++;
            }
        }

        long t0 = System.nanoTime();
        TileEntityUniversalCable head = (TileEntityUniversalCable) world.getTileEntity(baseX, baseY, baseZ);
        if (head != null) {
            CableNetworkManager.INSTANCE.rebuildImmediate(head);
            for (int tick = 0; tick < 100; tick++) {
                head.injectEnergyUnits(ForgeDirection.UNKNOWN, CableTier.IV.maxVoltage, 16L);
                if (head.getEnergyNetwork() != null) head.getEnergyNetwork().onTickReset();
            }
        }
        double avgMs = ((System.nanoTime() - t0) / 1_000_000.0) / 100.0;

        if (placed == 500 && tickingUniversalTEs == 0 && avgMs < 5.0) {
            pass("T2_ZERO_TICK_PERF", String.format("真实放置 500 根万用线缆，tickingTE=0，100次注入平均 %.4f ms/tick", avgMs));
        } else {
            fail("T2_ZERO_TICK_PERF", String.format("placed=%d, tickingTE=%d, avgMs=%.4f", placed, tickingUniversalTEs, avgMs));
        }
    }

    private void runT3CutterManualConnection(WorldServer world) {
        int x = ox, y = oy, z = oz;
        ensureChunkLoaded(world, x, z);
        ensureChunkLoaded(world, x + 1, z);
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        world.setBlock(x, y, z, ivBlock, CableSize.X4.ordinal(), 3);
        world.setBlock(x + 1, y, z, ivBlock, CableSize.X4.ordinal(), 3);

        TileEntityUniversalCable c1 = (TileEntityUniversalCable) world.getTileEntity(x, y, z);
        TileEntityUniversalCable c2 = (TileEntityUniversalCable) world.getTileEntity(x + 1, y, z);

        boolean initiallyDisconnected = !c1.isConnectedTo(ForgeDirection.EAST) && !c2.isConnectedTo(ForgeDirection.WEST);
        c1.toggleConnection(ForgeDirection.EAST);
        boolean afterToggleConnected = c1.isConnectedTo(ForgeDirection.EAST) && c2.isConnectedTo(ForgeDirection.WEST);
        c1.toggleConnection(ForgeDirection.EAST);
        boolean afterSecondToggleDisconnected = !c1.isConnectedTo(ForgeDirection.EAST)
            && !c2.isConnectedTo(ForgeDirection.WEST);

        if (initiallyDisconnected && afterToggleConnected && afterSecondToggleDisconnected) {
            pass("T3_CUTTER_MANUAL_CONN", "默认不自动乱连，剪线钳切换双向连接/断开均精确生效");
        } else {
            fail(
                "T3_CUTTER_MANUAL_CONN",
                "init=" + initiallyDisconnected + ", conn=" + afterToggleConnected + ", disconn="
                    + afterSecondToggleDisconnected);
        }
    }

    private void setupT4RealGTMultiTierAdaptivePower(WorldServer world) {
        t4MachineCoords.clear();
        int baseX = ox, baseY = oy, baseZ = oz + 10;
        ItemList[] machines = {
            ItemList.Machine_LV_Macerator,
            ItemList.Machine_MV_Macerator,
            ItemList.Machine_HV_Macerator,
            ItemList.Machine_EV_Macerator,
            ItemList.Machine_IV_Macerator
        };

        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);

        TileEntityUniversalCable firstCable = null;
        TileEntityUniversalCable prevCable = null;

        for (int i = 0; i < machines.length; i++) {
            int cx = baseX + i;
            ensureChunkLoaded(world, cx, baseZ);
            // 先放线缆，再在上方放真实 GT 机器（同时实测“先铺线后放机器”能自动入网通电！）
            world.setBlock(cx, baseY, baseZ, ivBlock, CableSize.X16.ordinal(), 3);
            TileEntityUniversalCable cable = (TileEntityUniversalCable) world.getTileEntity(cx, baseY, baseZ);
            if (firstCable == null) {
                firstCable = cable;
                t4EntryPos = new int[] { cx, baseY, baseZ };
            }
            if (prevCable != null) {
                cable.setConnected(ForgeDirection.WEST, true);
                prevCable.setConnected(ForgeDirection.EAST, true);
            }
            cable.setConnected(ForgeDirection.UP, true);
            prevCable = cable;

            placeGTOrAEBlock(world, fp, machines[i].get(1L), cx, baseY + 1, baseZ, ForgeDirection.SOUTH);
            t4MachineCoords.add(new int[] { cx, baseY + 1, baseZ });
        }

        firstCable.setConnected(ForgeDirection.DOWN, true);
        CableNetworkManager.INSTANCE.rebuildImmediate(firstCable);
    }

    private void verifyT4RealGTMultiTierAdaptivePower(WorldServer world) {
        long[] expectedVoltages = { 32L, 128L, 512L, 2_048L, 8_192L };

        StringBuilder details = new StringBuilder();
        boolean allOk = true;
        for (int i = 0; i < t4MachineCoords.size(); i++) {
            int[] p = t4MachineCoords.get(i);
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IBasicEnergyContainer container) {
                long stored = container.getStoredEU();
                long inV = container.getInputVoltage();
                details.append(String.format("T%d(inV=%d,EU=%d) ", i + 1, inV, stored));
                if (stored < expectedVoltages[i] * 5L || inV != expectedVoltages[i]) {
                    allOk = false;
                }
            } else {
                details.append(String.format("T%d(MISSING:%s) ", i + 1, te));
                allOk = false;
            }
        }

        if (allOk) {
            pass("T4_REAL_GT_ADAPTIVE_POWER", "IV 8192V 16A 直连 LV~IV 5台真实 GT 机器全部安全通电零爆炸: " + details);
        } else {
            fail("T4_REAL_GT_ADAPTIVE_POWER", "部分机器异常: " + details);
        }
    }

    private void runT6MixedTierBurnout(WorldServer world) {
        int x = ox + 15, y = oy, z = oz + 10;
        ensureChunkLoaded(world, x, z);
        ensureChunkLoaded(world, x + 1, z);
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        Block zpmBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.ZPM);

        world.setBlock(x, y, z, ivBlock, CableSize.X16.ordinal(), 3);
        world.setBlock(x + 1, y, z, zpmBlock, CableSize.X1.ordinal(), 3);

        TileEntityUniversalCable ivCable = (TileEntityUniversalCable) world.getTileEntity(x, y, z);
        ivCable.toggleConnection(ForgeDirection.EAST);

        Block ivAfter = world.getBlock(x, y, z);
        Block zpmAfter = world.getBlock(x + 1, y, z);
        boolean ivBurned = (ivAfter == Blocks.fire || ivAfter == Blocks.air);
        boolean zpmAlive = (zpmAfter == zpmBlock);

        if (ivBurned && zpmAlive) {
            pass("T6_MIXED_TIER_BURNOUT", "真实世界 IV 16x 与 ZPM 1x 相连后 IV 立即过压烧毁(" + ivAfter.getUnlocalizedName() + ")，ZPM 存活");
        } else {
            fail("T6_MIXED_TIER_BURNOUT", "ivAfter=" + ivAfter.getUnlocalizedName() + ", zpmAfter=" + zpmAfter.getUnlocalizedName());
        }
    }

    private void setupT7BottleneckOvercurrentBurnout(WorldServer world) {
        int x = ox + 25, y = oy, z = oz + 10;
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);

        ensureChunkLoaded(world, x, z);
        world.setBlock(x, y, z, ivBlock, CableSize.X1.ordinal(), 3);
        TileEntityUniversalCable thin1x = (TileEntityUniversalCable) world.getTileEntity(x, y, z);
        t7ThinPos = new int[] { x, y, z };

        TileEntityUniversalCable prev = thin1x;
        TileEntityUniversalCable thickEntry = null;
        for (int i = 1; i <= 4; i++) {
            ensureChunkLoaded(world, x + i, z);
            world.setBlock(x + i, y, z, ivBlock, CableSize.X16.ordinal(), 3);
            TileEntityUniversalCable thick = (TileEntityUniversalCable) world.getTileEntity(x + i, y, z);
            if (thickEntry == null) {
                thickEntry = thick;
                t7ThickPos = new int[] { x + i, y, z };
            }
            thick.setConnected(ForgeDirection.WEST, true);
            prev.setConnected(ForgeDirection.EAST, true);
            thick.setConnected(ForgeDirection.UP, true);
            prev = thick;

            placeGTOrAEBlock(world, fp, ItemList.Machine_IV_Macerator.get(1L), x + i, y + 1, z, ForgeDirection.SOUTH);
        }

        thickEntry.setConnected(ForgeDirection.DOWN, true);
        CableNetworkManager.INSTANCE.rebuildImmediate(thickEntry);
    }

    private void verifyT7BottleneckOvercurrentBurnout(WorldServer world) {
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        TileEntityUniversalCable thickEntry = (TileEntityUniversalCable) world
            .getTileEntity(t7ThickPos[0], t7ThickPos[1], t7ThickPos[2]);
        thickEntry.injectEnergyUnits(ForgeDirection.DOWN, CableTier.IV.maxVoltage, 4L);

        Block thinAfter = world.getBlock(t7ThinPos[0], t7ThinPos[1], t7ThinPos[2]);
        Block thickAfter = world.getBlock(t7ThickPos[0], t7ThickPos[1], t7ThickPos[2]);
        boolean thinBurned = (thinAfter == Blocks.fire || thinAfter == Blocks.air);
        boolean thickAlive = (thickAfter == ivBlock);

        if (thinBurned && thickAlive) {
            pass("T7_BOTTLENECK_OVERCURRENT", "IV 1x+16x 混接通入 4A 后 1x 细线真实烧毁(" + thinAfter.getUnlocalizedName() + ")，16x 粗线存活");
        } else {
            fail("T7_BOTTLENECK_OVERCURRENT", "thinAfter=" + thinAfter.getUnlocalizedName() + ", thickAfter=" + thickAfter.getUnlocalizedName());
        }
    }

    private void runT8OvervoltageInputProtection(WorldServer world) {
        int x = ox + 35, y = oy, z = oz + 10;
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        ensureChunkLoaded(world, x, z);

        placeGTOrAEBlock(world, fp, ItemList.Machine_LV_Macerator.get(1L), x, y + 1, z, ForgeDirection.SOUTH);
        world.setBlock(x, y, z, ivBlock, CableSize.X16.ordinal(), 3);
        TileEntityUniversalCable ivCable = (TileEntityUniversalCable) world.getTileEntity(x, y, z);
        ivCable.setConnected(ForgeDirection.UP, true);
        ivCable.setConnected(ForgeDirection.DOWN, true);
        CableNetworkManager.INSTANCE.rebuildImmediate(ivCable);

        long used = ivCable.injectEnergyUnits(ForgeDirection.DOWN, CableTier.ZPM.maxVoltage, 1L);
        Block cableAfter = world.getBlock(x, y, z);
        TileEntity lvTe = world.getTileEntity(x, y + 1, z);
        boolean cableBurned = (cableAfter == Blocks.fire || cableAfter == Blocks.air);
        boolean lvSafe = (lvTe instanceof IBasicEnergyContainer c && c.getStoredEU() == 0L);

        if (used == 0L && cableBurned && lvSafe) {
            pass("T8_OVERVOLTAGE_INPUT", "ZPM 131072V 注入 IV 线缆后线缆立即烧毁、返回 0A、下游 LV 真实机器安然无恙");
        } else {
            fail("T8_OVERVOLTAGE_INPUT", "used=" + used + ", cableAfter=" + cableAfter.getUnlocalizedName() + ", lvSafe=" + lvSafe);
        }
    }

    private void setupT5RealAE2SingleChannel40Devices(WorldServer world) {
        ae2WiredInterfaces.clear();
        int baseX = ox, baseY = oy + 5, baseZ = oz + 25;
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);

        ItemStack ctrlStack = AEApi.instance().definitions().blocks().creativeEnergyController().maybeStack(1).orNull();
        if (ctrlStack == null) {
            ctrlStack = AEApi.instance().definitions().blocks().controller().maybeStack(1).orNull();
            ItemStack cellStack = AEApi.instance().definitions().blocks().energyCellCreative().maybeStack(1).orNull();
            placeGTOrAEBlock(world, fp, cellStack, baseX - 1, baseY, baseZ, null);
        }
        placeGTOrAEBlock(world, fp, ctrlStack, baseX, baseY, baseZ, null);

        // 控制器东侧放 1 台普通 AE2 ME 接口作为 8 频道普通节点中继
        ItemStack ifaceStack = AEApi.instance().definitions().blocks().iface().maybeStack(1).orNull();
        placeGTOrAEBlock(world, fp, ifaceStack.copy(), baseX + 1, baseY, baseZ, null);
        ae2UpstreamRelayPos = new int[] { baseX + 1, baseY, baseZ };

        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        ae2CableEntryPos = new int[] { baseX + 2, baseY, baseZ };

        TileEntityUniversalCable prev = null;
        int placedIfaces = 0;
        ForgeDirection[] attachDirs = { ForgeDirection.UP, ForgeDirection.DOWN, ForgeDirection.NORTH, ForgeDirection.SOUTH };

        for (int i = 0; i < 10; i++) {
            int cx = baseX + 2 + i;
            ensureChunkLoaded(world, cx, baseZ);
            for (ForgeDirection dir : attachDirs) {
                if (placedIfaces >= 40) break;
                int ix = cx + dir.offsetX;
                int iy = baseY + dir.offsetY;
                int iz = baseZ + dir.offsetZ;
                placeGTOrAEBlock(world, fp, ifaceStack.copy(), ix, iy, iz, null);
                ae2WiredInterfaces.add(new int[] { ix, iy, iz });
                placedIfaces++;
            }

            world.setBlock(cx, baseY, baseZ, ivBlock, CableSize.X16.ordinal(), 3);
            TileEntityUniversalCable cable = (TileEntityUniversalCable) world.getTileEntity(cx, baseY, baseZ);
            cable.setConnected(ForgeDirection.WEST, true);
            if (prev != null) {
                prev.setConnected(ForgeDirection.EAST, true);
            }
            for (ForgeDirection dir : attachDirs) {
                cable.setConnected(dir, true);
            }
            prev = cable;
        }

        TileEntityUniversalCable entry = (TileEntityUniversalCable) world
            .getTileEntity(ae2CableEntryPos[0], ae2CableEntryPos[1], ae2CableEntryPos[2]);
        CableNetworkManager.INSTANCE.rebuildImmediate(entry);
    }

    private void verifyT5RealAE2SingleChannel40Devices(WorldServer world) {
        int activeCount = 0;
        int channelMetCount = 0;
        for (int[] p : ae2WiredInterfaces) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IGridHost host) {
                IGridNode node = host.getGridNode(ForgeDirection.UNKNOWN);
                if (node != null) {
                    if (node.isActive()) activeCount++;
                    if (node.meetsChannelRequirements()) channelMetCount++;
                }
            }
        }

        int relayUsedChannels = -1;
        TileEntity relayTe = world
            .getTileEntity(ae2UpstreamRelayPos[0], ae2UpstreamRelayPos[1], ae2UpstreamRelayPos[2]);
        if (relayTe instanceof IGridHost relayHost) {
            IGridNode relayNode = relayHost.getGridNode(ForgeDirection.UNKNOWN);
            if (relayNode instanceof GridNode gn) {
                relayUsedChannels = gn.getUsedChannels();
            }
        }

        int entryHosted = -1;
        int entryUsed = -1;
        TileEntity entryTe = world.getTileEntity(ae2CableEntryPos[0], ae2CableEntryPos[1], ae2CableEntryPos[2]);
        if (entryTe instanceof TileEntityUniversalCable cable) {
            entryHosted = cable.getHostedAEDeviceCount();
            IGridNode n = cable.getGridNode(ForgeDirection.UNKNOWN);
            if (n instanceof GridNode gn) entryUsed = gn.getUsedChannels();
        }

        // 严格校验：40/40全在线，中继精确占2频道（自身1+整条万用线缆1），万用线缆入口精确上报1频道，统计精确承载40台！
        if (activeCount == 40 && channelMetCount == 40 && relayUsedChannels == 2 && entryUsed == 1
            && entryHosted == 40) {
            pass(
                "T5_REAL_AE2_SINGLE_CHANNEL_40_DEVICES",
                String.format(
                    "40/40 台真实 ME 接口全部在线，上游 8 频道中继精确占用 %d 频道(自身1+线缆1)，线缆入口精确上报 %d 频道，统计承载 %d 台",
                    relayUsedChannels,
                    entryUsed,
                    entryHosted));
        } else {
            fail(
                "T5_REAL_AE2_SINGLE_CHANNEL_40_DEVICES",
                String.format(
                    "active=%d/40, channelMet=%d/40, relayUsed=%d(expect 2), entryUsed=%d(expect 1), hosted=%d(expect 40)",
                    activeCount,
                    channelMetCount,
                    relayUsedChannels,
                    entryUsed,
                    entryHosted));
        }
    }

    private void setupT9RealWirelessOneToMany(WorldServer world) {
        wirelessAeInterfaces.clear();
        wirelessGtMachines.clear();
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);

        wirelessHubPos = new int[] { ox, oy + 10, oz + 45 };
        wirelessNodeBPos = new int[] { ox + 32, oy + 10, oz + 45 };
        wirelessNodeCPos = new int[] { ox + 64, oy + 10, oz + 45 };

        ensureChunkLoaded(world, wirelessHubPos[0], wirelessHubPos[2]);
        ensureChunkLoaded(world, wirelessNodeBPos[0], wirelessNodeBPos[2]);
        ensureChunkLoaded(world, wirelessNodeCPos[0], wirelessNodeCPos[2]);

        // A 点：AE2 创意控制器 + IV 无线收发器
        ItemStack ctrlStack = AEApi.instance().definitions().blocks().creativeEnergyController().maybeStack(1).orNull();
        placeGTOrAEBlock(world, fp, ctrlStack, wirelessHubPos[0] - 1, wirelessHubPos[1], wirelessHubPos[2], null);
        world.setBlock(
            wirelessHubPos[0],
            wirelessHubPos[1],
            wirelessHubPos[2],
            CommonProxy.BLOCK_WIRELESS_TRANSCEIVER,
            CableTier.IV.ordinal(),
            3);
        TileEntityWirelessTransceiver hub = (TileEntityWirelessTransceiver) world
            .getTileEntity(wirelessHubPos[0], wirelessHubPos[1], wirelessHubPos[2]);
        hub.bindOrCreateByName("FieldTest-Main", fp);
        wirelessChannelId = hub.getChannelId();

        // B 点：放 3 台不同电压真实 GT 机器 (LV/HV/IV)，放在 UP/DOWN/EAST 面（均为合法进电面，显示屏朝 SOUTH）
        ItemList[] bMachines = { ItemList.Machine_LV_Macerator, ItemList.Machine_HV_Macerator, ItemList.Machine_IV_Macerator };
        ForgeDirection[] bDirs = { ForgeDirection.UP, ForgeDirection.DOWN, ForgeDirection.EAST };
        for (int i = 0; i < bMachines.length; i++) {
            int mx = wirelessNodeBPos[0] + bDirs[i].offsetX;
            int my = wirelessNodeBPos[1] + bDirs[i].offsetY;
            int mz = wirelessNodeBPos[2] + bDirs[i].offsetZ;
            placeGTOrAEBlock(world, fp, bMachines[i].get(1L), mx, my, mz, ForgeDirection.SOUTH);
            wirelessGtMachines.add(new int[] { mx, my, mz });
        }
        world.setBlock(
            wirelessNodeBPos[0],
            wirelessNodeBPos[1],
            wirelessNodeBPos[2],
            CommonProxy.BLOCK_WIRELESS_TRANSCEIVER,
            CableTier.IV.ordinal(),
            3);
        TileEntityWirelessTransceiver nodeB = (TileEntityWirelessTransceiver) world
            .getTileEntity(wirelessNodeBPos[0], wirelessNodeBPos[1], wirelessNodeBPos[2]);
        nodeB.bindToChannel(wirelessChannelId, "FieldTest-Main");
        nodeB.onNeighborTileChanged();

        // C 点：IV 无线收发器 + 10 格万用线缆挂 40 台真实 AE2 ME 接口
        world.setBlock(
            wirelessNodeCPos[0],
            wirelessNodeCPos[1],
            wirelessNodeCPos[2],
            CommonProxy.BLOCK_WIRELESS_TRANSCEIVER,
            CableTier.IV.ordinal(),
            3);
        TileEntityWirelessTransceiver nodeC = (TileEntityWirelessTransceiver) world
            .getTileEntity(wirelessNodeCPos[0], wirelessNodeCPos[1], wirelessNodeCPos[2]);
        nodeC.bindToChannel(wirelessChannelId, "FieldTest-Main");

        Block ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        ItemStack ifaceStack = AEApi.instance().definitions().blocks().iface().maybeStack(1).orNull();
        TileEntityUniversalCable prev = null;
        ForgeDirection[] attachDirs = { ForgeDirection.UP, ForgeDirection.DOWN, ForgeDirection.NORTH, ForgeDirection.SOUTH };
        int placed = 0;
        for (int i = 0; i < 10; i++) {
            int cx = wirelessNodeCPos[0] + 1 + i;
            int cy = wirelessNodeCPos[1];
            int cz = wirelessNodeCPos[2];
            ensureChunkLoaded(world, cx, cz);

            for (ForgeDirection dir : attachDirs) {
                if (placed >= 40) break;
                int ix = cx + dir.offsetX;
                int iy = cy + dir.offsetY;
                int iz = cz + dir.offsetZ;
                placeGTOrAEBlock(world, fp, ifaceStack.copy(), ix, iy, iz, null);
                wirelessAeInterfaces.add(new int[] { ix, iy, iz });
                placed++;
            }

            world.setBlock(cx, cy, cz, ivBlock, CableSize.X16.ordinal(), 3);
            TileEntityUniversalCable cable = (TileEntityUniversalCable) world.getTileEntity(cx, cy, cz);
            cable.setConnected(ForgeDirection.WEST, true);
            if (prev != null) {
                prev.setConnected(ForgeDirection.EAST, true);
            }
            for (ForgeDirection dir : attachDirs) {
                cable.setConnected(dir, true);
            }
            prev = cable;
        }
        TileEntityUniversalCable firstC = (TileEntityUniversalCable) world
            .getTileEntity(wirelessNodeCPos[0] + 1, wirelessNodeCPos[1], wirelessNodeCPos[2]);
        CableNetworkManager.INSTANCE.rebuildImmediate(firstC);
    }

    private void verifyT9RealWirelessOneToMany(WorldServer world) {
        int gtPowered = 0;
        StringBuilder gtInfo = new StringBuilder();
        for (int[] p : wirelessGtMachines) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IBasicEnergyContainer c) {
                gtInfo.append(String.format("(inV=%d,EU=%d) ", c.getInputVoltage(), c.getStoredEU()));
                if (c.getStoredEU() > 0L) gtPowered++;
            }
        }

        int aeOnline = 0;
        for (int[] p : wirelessAeInterfaces) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IGridHost h) {
                IGridNode n = h.getGridNode(ForgeDirection.UNKNOWN);
                if (n != null && n.isActive() && n.meetsChannelRequirements()) {
                    aeOnline++;
                }
            }
        }

        if (gtPowered == 3 && aeOnline == 40) {
            pass("T9_REAL_WIRELESS_ONE_TO_MANY", "跨 64 格一对多无线网络：B处 3/3 台 GT 机器全部安全通电 " + gtInfo + "，C处 40/40 台真实 ME 接口全部在线");
        } else {
            fail("T9_REAL_WIRELESS_ONE_TO_MANY", "gtPowered=" + gtPowered + "/3 " + gtInfo + ", aeOnline=" + aeOnline + "/40");
        }
    }

    private void triggerT10HubDestroyAndRecovery(WorldServer world) {
        world.setBlockToAir(wirelessHubPos[0], wirelessHubPos[1], wirelessHubPos[2]);
        world.setBlock(
            wirelessHubPos[0],
            wirelessHubPos[1],
            wirelessHubPos[2],
            CommonProxy.BLOCK_WIRELESS_TRANSCEIVER,
            CableTier.IV.ordinal(),
            3);
        TileEntityWirelessTransceiver newHub = (TileEntityWirelessTransceiver) world
            .getTileEntity(wirelessHubPos[0], wirelessHubPos[1], wirelessHubPos[2]);
        newHub.bindToChannel(wirelessChannelId, "FieldTest-Main");
    }

    private void verifyT10HubRecovery(WorldServer world) {
        int aeOnline = 0;
        for (int[] p : wirelessAeInterfaces) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IGridHost h) {
                IGridNode n = h.getGridNode(ForgeDirection.UNKNOWN);
                if (n != null && n.isActive() && n.meetsChannelRequirements()) {
                    aeOnline++;
                }
            }
        }
        if (aeOnline == 40) {
            pass("T10_WIRELESS_HUB_RECOVERY", "无线 Hub 破坏重建后 AE2 星型网络自动恢复，C处 40/40 台 ME 接口重新全线在线，零鬼影异常");
        } else {
            fail("T10_WIRELESS_HUB_RECOVERY", "Hub 重建后 aeOnline=" + aeOnline + "/40");
        }
    }

    // ==================== 真实玩家等价方块放置工具 ====================

    static void placeGTOrAEBlock(WorldServer world, FakePlayer fp, ItemStack stack, int x, int y, int z,
        ForgeDirection gtFrontFacing) {
        if (stack == null || stack.getItem() == null) return;
        ensureChunkLoaded(world, x, z);
        world.setBlockToAir(x, y, z);

        Block prevBelow = world.getBlock(x, y - 1, z);
        int prevBelowMeta = world.getBlockMetadata(x, y - 1, z);
        boolean placedTempSupport = false;
        if (prevBelow == Blocks.air || prevBelow.isReplaceable(world, x, y - 1, z)) {
            world.setBlock(x, y - 1, z, Blocks.stone, 0, 2);
            placedTempSupport = true;
        }

        stack.copy().tryPlaceItemIntoWorld(fp, world, x, y - 1, z, 1, 0.5F, 0.5F, 0.5F);

        if (placedTempSupport) {
            world.setBlock(x, y - 1, z, prevBelow, prevBelowMeta, 2);
        }

        if (gtFrontFacing != null) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof IGregTechTileEntity gt) {
                gt.setFrontFacing(gtFrontFacing);
            }
        }
    }

    private void pass(String id, String msg) {
        passedCount++;
        String line = "[PASS] " + id + " : " + msg;
        reportLines.add(line);
        UniversalCableMod.LOG.info("[UC-FieldTest] {}", line);
        sendChat(line);
    }

    private void fail(String id, String msg) {
        failedCount++;
        String line = "[FAIL] " + id + " : " + msg;
        reportLines.add(line);
        UniversalCableMod.LOG.error("[UC-FieldTest] {}", line);
        sendChat(line);
    }

    private void sendChat(String msg) {
        if (notifyTarget != null) {
            notifyTarget.addChatMessage(new ChatComponentText(msg));
        }
    }

    private void finalizeReport() {
        String summary = String.format(
            "=== SUMMARY: %d PASSED, %d FAILED (TOTAL %d) ===",
            passedCount,
            failedCount,
            passedCount + failedCount);
        reportLines.add(summary);
        UniversalCableMod.LOG.info("[UC-FieldTest] {}", summary);
        sendChat(summary);

        String reportPath = System.getProperty("gtnhuniversalcable.autotest.report");
        if (reportPath != null && !reportPath.trim().isEmpty()) {
            writeReportFile(new File(reportPath));
        }
        String ts = new SimpleDateFormat("yyyy-MM-dd HH-mm-ss").format(new Date());
        writeReportFile(new File("logs", "uc-fieldtest-" + ts + ".log"));

        if (autoShutdownAfterRun) {
            UniversalCableMod.LOG.info("[UC-FieldTest] Auto-test finished, requesting server stop.");
            MinecraftServer server = MinecraftServer.getServer();
            if (server != null) {
                server.initiateShutdown();
            }
        }
    }

    private void writeReportFile(File file) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try (PrintWriter pw = new PrintWriter(
                new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
                for (String line : reportLines) {
                    pw.println(line);
                }
            }
        } catch (Exception e) {
            UniversalCableMod.LOG.error("[UC-FieldTest] Failed writing report file: " + file, e);
        }
    }
}
