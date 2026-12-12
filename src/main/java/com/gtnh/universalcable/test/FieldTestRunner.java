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
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;

import appeng.api.AEApi;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.me.GridNode;
import appeng.parts.PartPlacement;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IBasicEnergyContainer;
import gregtech.api.interfaces.tileentity.IEnergyConnected;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTECable;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;

/**
 * 真实 GTNH 世界内的集成测试：验证万用线缆就是 GT 线缆，并在其上叠加 AE2 单频道与无线功能。
 */
public final class FieldTestRunner {
    public static volatile boolean ioRequested;
    public static volatile int ioPages;
    public static volatile com.cleanroommc.modularui.screen.ModularPanel ioPanel;
    public static volatile com.cleanroommc.modularui.screen.ModularPanel wirelessPanel;
    private IOFieldTest io(WorldServer world) { return new IOFieldTest(world, ox + 9, oy + 17, oz - 7); }
    private UpgradeFieldTest upgrade(WorldServer world) { return new UpgradeFieldTest(world, ox + 22, oy + 17, oz + 7); }

    public static final FieldTestRunner INSTANCE = new FieldTestRunner();
    public static final boolean AUTO_TEST_ENABLED = Boolean.getBoolean("gtnhuniversalcable.autotest");

    /** 客户端截图目标：手持剪线钳看向的万用线缆坐标；截图完成后由客户端置 {@link #screenshotsDone}。 */
    public static volatile int[] camera;
    public static volatile boolean screenshotsDone;
    public static volatile boolean galleryRequested;
    public static volatile boolean closeupRequested;
    public static volatile String neiProblem;
    public static final String TEST_CHANNEL = "无线测试-T38";
    public static volatile boolean wirelessRequested;
    public static volatile boolean openedWireless;
    public static volatile ChunkPosition partCamera;
    public static volatile boolean openedPart;

    private enum Stage {
        IDLE,
        WAIT_WORLD_READY,
        SETUP,
        POWER,
        VERIFY_POWER,
        VERIFY_AE,
        VERIFY_HUB_RECOVERY,
        SCREENSHOT,
        PART_SCREENSHOT,
        REOPEN,
        VERIFY_REJOIN,
        FINALIZE
    }

    public volatile boolean requestRejoin;
    public volatile boolean rejoined;
    private Stage stage = Stage.IDLE;
    private int waitTicks;
    private int counter;
    private ICommandSender notifyTarget;
    private boolean autoShutdownAfterRun;
    private final List<String> reportLines = new ArrayList<>();
    private int passedCount;
    private int failedCount;
    private volatile boolean finished;

    private int ox, oy, oz;
    private ChunkPosition highCurrent, gallery;

    private int[] powerEntry;
    private final List<int[]> powerMachines = new ArrayList<>();
    private final List<int[]> powerWires = new ArrayList<>();

    private int[] mixedLow, mixedHigh;

    private final List<int[]> zeroTickCables = new ArrayList<>();
    private int t13TickingBeforeClick = -1;
    private boolean t13WokeOnClick;

    private final List<int[]> wiredInterfaces = new ArrayList<>();
    private int[] wiredRelay;
    private int[] wiredEntry;

    private final List<int[]> wirelessInterfaces = new ArrayList<>();
    private final List<int[]> wirelessMachines = new ArrayList<>();
    private int[] wirelessHub, wirelessNodeB, wirelessNodeC;
    private UUID wirelessChannelId;

    private FieldTestRunner() {}

    public boolean isFinished() {
        return finished;
    }

    public void startAutoTest() {
        if (stage != Stage.IDLE) return;
        reset(null, true);
        stage = Stage.WAIT_WORLD_READY;
        waitTicks = 40;
        UniversalCableMod.LOG.info("[UC-FieldTest] Scheduled automatic in-world integration test suite.");
    }

    public void startManualTest(ICommandSender sender) {
        reset(sender, false);
        stage = Stage.SETUP;
        sendChat("[UC-FieldTest] 开始执行万用线缆实机集成测试...");
    }

    private void reset(ICommandSender sender, boolean auto) {
        notifyTarget = sender;
        autoShutdownAfterRun = auto;
        finished = false;
        reportLines.clear();
        passedCount = failedCount = 0;
        waitTicks = counter = 0;
        oy = 0;
        camera = null;
        galleryRequested = false;
        closeupRequested = false;
        neiProblem = "客户端未检查 NEI";
        wirelessRequested = openedWireless = false;
        screenshotsDone = false;
        ioPages = 0;
        ioPanel = null;
        wirelessPanel = null;
        t13TickingBeforeClick = -1;
        t13WokeOnClick = false;
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || stage == Stage.IDLE) return;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.worldServers == null || server.worldServers.length == 0) return;
        WorldServer world = server.worldServers[0];
        if (world == null) return;
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }

        switch (stage) {
            case WAIT_WORLD_READY -> stage = Stage.SETUP;
            case SETUP -> {
                if (oy == 0) {
                    ChunkCoordinates sp = world.getSpawnPoint();
                    ox = sp.posX;
                    oy = 120;
                    oz = sp.posZ;
                    highCurrent = new ChunkPosition(ox - 2, oy + 6, oz - 28);
                    gallery = new ChunkPosition(ox - 9, oy + 38, oz - 14);
                }
                safeRun("T1_GT_REGISTRATION", this::runT1Registration);
                safeRun("T2_GT_IDENTITY", () -> runT2Identity(world));
                safeRun("T3_SETUP", () -> setupT3WireCutter(world));
                safeRun("T4_SETUP", () -> setupT4Power(world));
                safeRun("T8_SETUP", () -> setupT8MixedTier(world));
                safeRun("T5_SETUP", () -> setupT5Wired(world));
                safeRun("T9_SETUP", () -> setupT9Wireless(world));
                safeRun("T33_SETUP", () -> setupHighCurrent(world));
                safeRun("T21_SETUP", () -> ports(world).setupPorts());
                safeRun("T17_SETUP", () -> bench(world).bench());
                safeRun("T18_SETUP", () -> parts(world).setupDrops());
                safeRun("T14_PARTS", () -> pass("T14_PARTS", parts(world).setup()));
                safeRun("T27_SETUP", () -> acceptor(world).setupAcceptor());
                safeRun("T28_SETUP", () -> remotePort(world).setupRemotePort());
                safeRun("T29_SETUP", () -> hatches(world).setupHatches());
                safeRun("T39_SETUP", () -> io(world).setup());
                safeRun("T39_RECIPE", () -> pass("T39_RECIPE", io(world).recipe()));
                safeRun("T49_UPGRADE_SETUP", () -> upgrade(world).setup());
                safeRun("T30_SETUP_GLASS", () -> branch(world, false).setupBranch(false));
                safeRun("T30_SETUP_DENSE", () -> branch(world, true).setupBranch(true));
                safeRun("T50_SETUP", () -> pathing(world).setup());
                counter = 0;
                waitTicks = 25; // GT 机器 mTickTimer 需超过 20 才开始收电
                stage = Stage.POWER;
            }
            case POWER -> {
                if (counter == 0) safeRun("T18_BURN", () -> parts(world).burn());
                if (counter == 10) safeRun("T33_WIRELESS_64A", () -> checkHighCurrent(world));
                if (counter == 12) {
                    safeRun("T28_TUNE", () -> remotePort(world).tuneRemotePort());
                    safeRun("T29_CONNECT", () -> hatches(world).connectHatches());
                    safeRun("T40_CONNECT", () -> io(world).connect());
                    safeRun("T49_UPGRADE_CONNECT", () -> upgrade(world).connect());
                    safeRun("T30_CONNECT_GLASS", () -> branch(world, false).connectBranch());
                    safeRun("T30_CONNECT_DENSE", () -> branch(world, true).connectBranch());
                }
                for (var port : PartFieldTest.Port.values()) {
                    if (counter == port.tuneTick) safeRun("T21_TUNE", () -> ports(world).tune(port));
                }
                if (counter % 3 == 2 && counter <= 14) {
                    int step = counter / 3;
                    safeRun("T52_INCREMENTAL_PATHING", () -> {
                        String detail = pathing(world).incrementalStep(step);
                        if (detail != null) pass("T52_INCREMENTAL_PATHING", detail);
                    });
                }
                safeRun("T4_INJECT", () -> inject(world, powerEntry));
                safeRun("T9_INJECT", () -> inject(world, wirelessHub));
                if (++counter >= 20) stage = Stage.VERIFY_POWER;
            }
            case VERIFY_POWER -> {
                safeRun("T4_ADAPTIVE_POWER", () -> verifyT4Power(world));
                safeRun("T8_MIXED_TIER_BURN", () -> verifyT8MixedTier(world));
                waitTicks = 40;
                stage = Stage.VERIFY_AE;
            }
            case VERIFY_AE -> {
                safeRun("T50_PATHING_PERF", () -> pass("T50_PATHING_PERF", pathing(world).measure()));
                safeRun("T51_DOWNSTREAM_AE_CABLE", () -> pass("T51_DOWNSTREAM_AE_CABLE", pathing(world).verifyDownstream()));
                safeRun("T50_TEARDOWN", () -> pathing(world).teardown());
                safeRun("T18_DROPS", () -> {
                    parts(world).verifyDrops();
                    pass("T18_DROPS", "旧线挖拆掉落新版，过压及混压退还部件和库存，高电流下部件与库存原位保留");
                });
                safeRun("T21_PORTS", () -> {
                    ports(world).verifyPorts(false);
                    pass("T21_PORTS", "原生 P2P 调谐、物品、流体及 GT 传电");
                });
                safeRun("T22_LAYERS", () -> {
                    parts(world).checkLayers();
                    pass("T22_LAYERS", "接口、RF、OC、BC 端口及所有部件外侧节点隔离");
                });
                safeRun("T25_PLANES_SETUP", () -> parts(world).triggerPlanes());
                safeRun("T17_TRANSFER", () -> bench(world).transfer());
                safeRun("T19_CONFLICT", () -> {
                    parts(world).conflicts();
                    pass("T19_CONFLICT", "覆盖板、部件、连接互斥，邻格反连受阻，失败不扣物品");
                });
                safeRun("T15_PART_NETWORK", () -> pass("T15_PART_NETWORK", parts(world).verify(false)));
                safeRun("T27_AE_POWER", () -> pass("T27_AE_POWER", acceptor(world).verifyAcceptor()));
                safeRun("T28_REMOTE_P2P", () -> pass("T28_REMOTE_P2P", remotePort(world).verifyRemotePort()));
                safeRun("T29_ME_HATCHES", () -> pass("T29_ME_HATCHES", hatches(world).verifyHatches()));
                safeRun("T30_GLASS_BRANCH",
                    () -> pass("T30_GLASS_BRANCH", branch(world, false).verifyBranch()));
                safeRun("T30_DENSE_BRANCH",
                    () -> pass("T30_DENSE_BRANCH", branch(world, true).verifyBranch()));
                safeRun("T37_ME_BULK", () -> pass("T37_ME_BULK", branch(world, true).verifyBulkCharge()));
                safeRun("T31_ME_BRANCH_POWER",
                    () -> pass("T31_ME_BRANCH_POWER", branch(world, false).verifyBranchPower()));
                safeRun("T13_SETUP", () -> checkT13Asleep(world));
                safeRun("T3_GT_WIRE_CUTTER", () -> runT3WireCutter(world));
                safeRun("T5_AE2_SINGLE_CHANNEL", () -> verifyT5Wired(world));
                safeRun("T9_WIRELESS_ONE_TO_MANY", () -> verifyT9Wireless(world));
                safeRun("T10_SETUP", () -> triggerT10HubRebuild(world));
                waitTicks = 40;
                stage = Stage.VERIFY_HUB_RECOVERY;
            }
            case VERIFY_HUB_RECOVERY -> {
                safeRun("T40_CHANNEL", () -> pass("T40_CHANNEL", io(world).network()));
                safeRun("T41_LCR", () -> pass("T41_LCR", io(world).reactor()));
                safeRun("T47_ROLES", () -> pass("T47_ROLES", io(world).restricted()));
                safeRun("T42_STORAGE", () -> pass("T42_STORAGE", io(world).storage(false)));
                safeRun("T45_FEED", () -> pass("T45_FEED", io(world).startProduction()));
                safeRun("T49_UPGRADE_TOOL", () -> pass("T49_UPGRADE_TOOL", upgrade(world).verify()));
                safeRun("T10_WIRELESS_HUB_RECOVERY", () -> verifyT10HubRecovery(world));
                safeRun("T25_PLANES", () -> {
                    parts(world).verifyPlanes();
                    pass("T25_PLANES", "形成、破坏、精准破坏面板及存储监控器联动");
                });
                safeRun("T26_TOGGLE", () -> {
                    parts(world).switches();
                    pass("T26_TOGGLE", "开关总线与反相开关响应红石通断");
                });
                safeRun("T17_BENCH", () -> {
                    bench(world).verifyBench(false);
                    pass("T17_BENCH", "存储、输入、输出、样板、发信器与安全终端联动");
                });
                safeRun("T13_ZERO_TICK", () -> verifyT13ZeroTick(world));
                if (AUTO_TEST_ENABLED && !world.playerEntities.isEmpty()) {
                    safeRun("T12_SETUP", () -> setupScreenshot(world));
                    counter = 0;
                    stage = Stage.SCREENSHOT;
                } else {
                    stage = Stage.FINALIZE;
                }
            }
            case SCREENSHOT -> {
                if (ioRequested) {
                    ioRequested = false;
                    safeRun("T46_PRODUCTION", () -> pass("T46_PRODUCTION", io(world).finishProduction()));
                    safeRun("T43_OPEN", () -> io(world).open());
                }
                if (galleryRequested) {
                    galleryRequested = false;
                    safeRun("T34_GALLERY", () -> setupGallery(world));
                }
                if (closeupRequested) {
                    closeupRequested = false;
                    var viewer = (EntityPlayerMP) world.playerEntities.get(0);
                    viewer.playerNetServerHandler.setPlayerLocation(gallery.chunkPosX + 13.8, gallery.chunkPosY + 1.38,
                        gallery.chunkPosZ + 2.5, 128, 10);
                }
                if (wirelessRequested) {
                    wirelessRequested = false;
                    safeRun("T38_OPEN", () -> openWireless(world));
                }
                if (screenshotsDone) {
                    if (ioPages == 15) pass("T43_PAGES", "四页分别通过返回按钮或 Esc 退回同一主菜单");
                    else fail("T43_PAGES", "页面掩码=" + ioPages);
                    pass("T12_SCREENSHOT", "已截取剪线钳、明暗背景八档线缆、分叉、背包和 AE2 短接头近照");
                    if (neiProblem == null) pass("T35_NEI", "NEI 仅列出八档正式线缆，40 个 ID 的物品提示均显示无限电流");
                    else fail("T35_NEI", neiProblem);
                    safeRun("T38_WIRELESS_GUI", () -> verifyWirelessChannel(world));
                    camera = null;
                    openedPart = false;
                    safeRun("T23_AIM", () -> parts(world).aim());
                    counter = 0;
                    stage = Stage.PART_SCREENSHOT;
                } else if (++counter > 600) {
                    fail("T12_SCREENSHOT", "客户端 30 秒内未完成截图");
                    camera = null;
                    stage = Stage.FINALIZE;
                }
            }
            case PART_SCREENSHOT -> {
                if (partCamera == null || ++counter > 400) {
                    partCamera = null;
                    if (openedPart) pass("T23_PART_GUI", "客户端实际射线命中并打开合成终端 GUI");
                    else fail("T23_PART_GUI", "未打开合成终端 GUI");
                    if (autoShutdownAfterRun) {
                        rejoined = false;
                        requestRejoin = true;
                        stage = Stage.REOPEN;
                    } else stage = Stage.FINALIZE;
                }
            }
            case REOPEN -> {
                if (rejoined) {
                    waitTicks = 100;
                    stage = Stage.VERIFY_REJOIN;
                }
            }
            case VERIFY_REJOIN -> {
                safeRun("T44_RELOAD", () -> pass("T44_RELOAD", io(world).storage(true) + io(world).network()));
                safeRun("T48_DROPS", () -> pass("T48_DROPS", io(world).dismantle()));
                safeRun("T24_PORTS_REJOIN", () -> {
                    ports(world).verifyPorts(true);
                    pass("T24_PORTS_REJOIN", "重进后 P2P 频率、物品、流体及 GT 传电");
                });
                safeRun("T20_BENCH_REJOIN", () -> {
                    bench(world).verifyBench(true);
                    pass("T20_BENCH_REJOIN", "重进后配置与库存、阈值、样板和权限复验通过");
                });
                safeRun("T16_PART_REJOIN", () -> pass("T16_PART_REJOIN", parts(world).verify(true)));
                safeRun("T32_HATCH_REJOIN", () -> pass("T32_HATCH_REJOIN", hatches(world).verifyHatches()));
                safeRun("T11_REJOIN", () -> verifyT11Rejoin(world));
                safeRun("T34_LEGACY_REJOIN", () -> verifyGallery(world));
                stage = Stage.FINALIZE;
            }
            case FINALIZE -> {
                finalizeReport();
                stage = Stage.IDLE;
                finished = true;
            }
            default -> stage = Stage.IDLE;
        }
    }

    // ==================== T1：GT MetaTileEntity 注册 ====================

    private PartFieldTest ports(WorldServer world) {
        return new PartFieldTest(world, ox, oy + 12, oz + 8);
    }

    private PartFieldTest bench(WorldServer world) {
        return new PartFieldTest(world, ox, oy + 12, oz - 8);
    }

    private PartFieldTest acceptor(WorldServer world) {
        return new PartFieldTest(world, ox, oy + 12, oz + 16);
    }

    private PartFieldTest remotePort(WorldServer world) {
        return new PartFieldTest(world, ox, oy + 12, oz - 16);
    }

    private PartFieldTest hatches(WorldServer world) {
        return new PartFieldTest(world, ox, oy + 12, oz + 32);
    }

    private PartFieldTest branch(WorldServer world, boolean dense) {
        return new PartFieldTest(world, ox, oy + 12, dense ? oz - 28 : oz - 24);
    }

    private PathingBenchFieldTest pathing(WorldServer world) {
        return new PathingBenchFieldTest(world, ox - PathingBenchFieldTest.LENGTH / 2, oy + 20, oz - 60);
    }

    private PartFieldTest parts(WorldServer world) {
        return new PartFieldTest(world, ox - 15, oy + 12, oz);
    }

    private void runT1Registration() {
        int ok = 0;
        StringBuilder bad = new StringBuilder();
        for (CableTier tier : CableTier.VALUES) {
            for (CableSize size : CableSize.VALUES) {
                IMetaTileEntity mte = GregTechAPI.METATILEENTITIES[UniversalCables.id(tier, size)];
                if (mte instanceof MTEUniversalCable cable && cable instanceof MTECable && cable.mVoltage == tier.maxVoltage
                    && cable.mAmperage == Long.MAX_VALUE && cable.getCollisionThickness() == 6 / 16F
                    && cable.mCableLossPerMeter == 0 && cable.mInsulated) ok++;
                else bad.append(tier.tierName).append('/').append(size.suffix).append(' ');
            }
        }
        ItemStack sample = UniversalCables.stack(CableTier.IV, 1);
        List<ItemStack> creative = new ArrayList<>();
        if (AUTO_TEST_ENABLED) GregTechAPI.sBlockMachines.getSubBlocks(sample.getItem(), GregTechAPI.TAB_GREGTECH, creative);
        long visible = creative.stream().filter(FieldTestRunner::isUniversalCableStack).count();
        boolean gtItem = sample.getItem() == net.minecraft.item.Item.getItemFromBlock(GregTechAPI.sBlockMachines);

        int recipes = 0;
        var outputs = new java.util.HashSet<Integer>();
        for (GTRecipe recipe : RecipeMaps.assemblerRecipes.getAllRecipes()) {
            if (recipe == null || recipe.mOutputs == null) continue;
            for (ItemStack out : recipe.mOutputs) {
                if (out == null) continue;
                if (isUniversalCableStack(out)) outputs.add(out.getItemDamage());
                if (isUniversalCableStack(out) || out.getItem() == CommonProxy.ITEM_WIRELESS_LINKER
                    || out.getItem() == net.minecraft.item.Item.getItemFromBlock(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER)) {
                    recipes++;
                    break;
                }
            }
        }
        String name = sample.getDisplayName();
        if (ok == UniversalCables.COUNT && gtItem && recipes == 17 && outputs.size() == 8
            && outputs.stream().noneMatch(UniversalCables::isLegacy) && (!AUTO_TEST_ENABLED || visible == 8)) {
            pass("T1_GT_REGISTRATION", String.format(
                "8 档物品，40 个兼容 ID 均为绝缘 MTECable（ID %d..%d，物品 gt.blockmachines，示例名「%s」），组装机配方 %d 条",
                UniversalConfig.cableMteIdBase, UniversalConfig.cableMteIdBase + UniversalCables.COUNT - 1, name, recipes));
        } else {
            fail("T1_GT_REGISTRATION", "ok=" + ok + "/40, gtItem=" + gtItem + ", visible=" + visible + ", recipes=" + recipes + ", bad=" + bad);
        }
    }

    public static boolean isUniversalCableStack(ItemStack stack) {
        if (stack.getItem() != net.minecraft.item.Item.getItemFromBlock(GregTechAPI.sBlockMachines)) return false;
        int id = stack.getItemDamage() - UniversalConfig.cableMteIdBase;
        return id >= 0 && id < UniversalCables.COUNT;
    }

    // ==================== T2：放置后就是 GT 线缆 ====================

    private void runT2Identity(WorldServer world) {
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox, y = oy, z = oz - 6;
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X4, 1), x, y, z, null);
        placeGTOrAEBlock(world, fp, GTOreDictUnificator.get(OrePrefixes.wireGt01, Materials.SuperconductorIV, 1L),
            x + 1, y, z, null);

        TileEntity te = world.getTileEntity(x, y, z);
        TileEntity plain = world.getTileEntity(x + 1, y, z);
        Block block = world.getBlock(x, y, z);
        int meta = world.getBlockMetadata(x, y, z);
        boolean isGtPipe = te instanceof BaseMetaPipeEntity && te instanceof IGregTechTileEntity base
            && base.getMetaTileEntity() instanceof MTECable && base.getMetaTileEntity() instanceof MTEUniversalCable;
        boolean gtBlock = block == GregTechAPI.sBlockMachines;
        String tool = block.getHarvestTool(meta);
        boolean aeVisible = te instanceof IGridHost host && host.getGridNode(ForgeDirection.UNKNOWN) != null;
        boolean plainUntouched = plain instanceof BaseMetaPipeEntity && plain instanceof IGregTechTileEntity p
            && p.getMetaTileEntity() instanceof MTECable
            && !(p.getMetaTileEntity() instanceof MTEUniversalCable)
            && ((IGridHost) plain).getGridNode(ForgeDirection.UNKNOWN) == null
            && appeng.parts.PartPlacement.getExistingHost(plain) == null;
        if (isGtPipe && gtBlock && "cutter".equals(tool) && aeVisible && plainUntouched) {
            pass("T2_GT_IDENTITY", "放置后方块为 GT BlockMachines、TE 为 BaseMetaPipeEntity、MTE 为 MTECable，挖掘工具 cutter；"
                + "AE2 可见节点，相邻原版 GT 超导线不受影响");
        } else {
            fail("T2_GT_IDENTITY", "te=" + te + ", gtBlock=" + gtBlock + ", tool=" + tool + ", aeVisible=" + aeVisible
                + ", plainUntouched=" + plainUntouched);
        }
    }

    // ==================== T3：真实 GT 剪线钳走玩家右键链路 ====================

    private void setupT3WireCutter(WorldServer world) {
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox, y = oy, z = oz - 3;
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X4, 1), x, y, z, null);
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X4, 1), x + 1, y, z, null);
    }

    /** 放置数十 tick 后再点击（GT 拒绝 getTimer()<1 的方块交互），且假玩家站在 8 格以内（isUseableByPlayer）。 */
    private void runT3WireCutter(WorldServer world) {
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox, y = oy, z = oz - 3;
        fp.setPosition(x + 0.5, y, z + 2.5);
        MTEUniversalCable a = cable(world, x, y, z), b = cable(world, x + 1, y, z);

        ItemStack cutter = createTestWireCutter();
        fp.inventory.mainInventory[fp.inventory.currentItem] = cutter;
        boolean before = a.isConnectedAtSide(ForgeDirection.EAST) || b.isConnectedAtSide(ForgeDirection.WEST);
        clickWithHeldItem(world, fp, x, y, z, ForgeDirection.EAST);
        t13WokeOnClick = world.loadedTileEntityList.contains(world.getTileEntity(x, y, z));
        boolean connected = a.isConnectedAtSide(ForgeDirection.EAST) && b.isConnectedAtSide(ForgeDirection.WEST);
        clickWithHeldItem(world, fp, x, y, z, ForgeDirection.EAST);
        boolean disconnected = !a.isConnectedAtSide(ForgeDirection.EAST) && !b.isConnectedAtSide(ForgeDirection.WEST);
        fp.inventory.mainInventory[fp.inventory.currentItem] = null;

        if (!before && connected && disconnected) {
            pass("T3_GT_WIRE_CUTTER", "真实铁剪线钳经玩家右键链路由 GT 原生处理：连接与断开均双向生效");
        } else {
            fail("T3_GT_WIRE_CUTTER", "before=" + before + ", connected=" + connected + ", disconnected=" + disconnected);
        }
    }

    private static void clickWithHeldItem(WorldServer world, FakePlayer fp, int x, int y, int z, ForgeDirection side) {
        ItemStack held = fp.getCurrentEquippedItem();
        float hx = 0.5F + side.offsetX * 0.5F, hy = 0.5F + side.offsetY * 0.5F, hz = 0.5F + side.offsetZ * 0.5F;
        fp.theItemInWorldManager.activateBlockOrUseItem(fp, world, held, x, y, z, side.ordinal(), hx, hy, hz);
    }

    public static ItemStack createTestWireCutter() {
        try {
            Class<?> toolClass = Class.forName("gregtech.common.items.MetaGeneratedTool01");
            Object instance = toolClass.getField("INSTANCE").get(null);
            java.lang.reflect.Method method = toolClass.getMethod(
                "getToolWithStats", int.class, int.class, Materials.class, Materials.class, long[].class);
            ItemStack stack = (ItemStack) method.invoke(
                instance, gregtech.common.items.IDMetaTool01.WIRECUTTER.ID, 1, Materials.Iron, Materials.Iron, null);
            if (stack != null) return stack;
        } catch (Throwable ignored) {}
        return GregTechAPI.sWireCutterList.iterator().next().toStack();
    }

    // ==================== T4：自适应降压，与原版 GT 线缆混接 ====================

    private void setupT4Power(WorldServer world) {
        powerMachines.clear();
        powerWires.clear();
        zeroTickCables.clear();
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox, y = oy, z = oz + 10;
        // x..x+3 万用 IV 线缆，x+4 原版 GT IV 超导线，x+5 万用线缆；
        // x+1 顶上 LV 打粉机、x+3 顶上 HV 打粉机、x+5 顶上 IV 打粉机（经原版超导线转送）；
        // x+2 南侧接一段原版 LV 锡线缆，其上一台 LV 打粉机（万用网络按锡线缆额定电压降压送入）
        for (int i = 0; i <= 5; i++) {
            ItemStack stack = i == 4 ? GTOreDictUnificator.get(OrePrefixes.wireGt04, Materials.SuperconductorIV, 1L)
                : UniversalCables.stack(CableTier.IV, CableSize.X16, 1);
            placeGTOrAEBlock(world, fp, stack, x + i, y, z, null);
            if (i != 4) zeroTickCables.add(new int[] { x + i, y, z });
        }
        powerWires.add(new int[] { x + 4, y, z });
        ItemList[] machines = { ItemList.Machine_LV_Macerator, ItemList.Machine_HV_Macerator, ItemList.Machine_IV_Macerator };
        for (int i = 0; i < 3; i++) {
            int mx = x + 1 + i * 2;
            placeGTOrAEBlock(world, fp, machines[i].get(1L), mx, y + 1, z, ForgeDirection.SOUTH);
            powerMachines.add(new int[] { mx, y + 1, z });
        }
        placeGTOrAEBlock(world, fp, GTOreDictUnificator.get(OrePrefixes.cableGt01, Materials.Tin, 1L), x + 2, y, z + 1, null);
        powerWires.add(new int[] { x + 2, y, z + 1 });
        placeGTOrAEBlock(world, fp, ItemList.Machine_LV_Macerator.get(1L), x + 2, y + 1, z + 1, ForgeDirection.SOUTH);
        powerMachines.add(new int[] { x + 2, y + 1, z + 1 });

        for (int i = 0; i <= 5; i++) {
            var pipe = connectable(world, x + i, y, z);
            if (i < 5) pipe.connect(ForgeDirection.EAST);
            if (i % 2 == 1) pipe.connect(ForgeDirection.UP);
        }
        cable(world, x + 2, y, z).connect(ForgeDirection.SOUTH);
        connectable(world, x + 2, y, z + 1).connect(ForgeDirection.UP);
        cable(world, x, y, z).connect(ForgeDirection.DOWN);
        powerEntry = new int[] { x, y, z };
    }

    private static gregtech.api.interfaces.metatileentity.IConnectable connectable(WorldServer world, int x, int y, int z) {
        return (gregtech.api.interfaces.metatileentity.IConnectable) ((IGregTechTileEntity) world.getTileEntity(x, y, z))
            .getMetaTileEntity();
    }

    private static void inject(WorldServer world, int[] pos) {
        if (pos != null && world.getTileEntity(pos[0], pos[1], pos[2]) instanceof IEnergyConnected target) {
            target.injectEnergyUnits(ForgeDirection.DOWN, CableTier.IV.maxVoltage, 4L);
        }
    }

    private void verifyT4Power(WorldServer world) {
        StringBuilder details = new StringBuilder();
        int powered = 0;
        for (int[] p : powerMachines) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te instanceof IBasicEnergyContainer c) {
                details.append(String.format("(maxIn=%dV,EU=%d) ", c.getInputVoltage(), c.getStoredEU()));
                if (c.getStoredEU() > 0) powered++;
            } else details.append("(missing) ");
        }
        int wiresAlive = 0;
        for (int[] p : powerWires) {
            if (world.getTileEntity(p[0], p[1], p[2]) instanceof BaseMetaPipeEntity) wiresAlive++;
        }
        int cablesAlive = 0;
        for (int[] p : zeroTickCables) {
            if (cable(world, p[0], p[1], p[2]) != null) cablesAlive++;
        }
        if (powered == powerMachines.size() && wiresAlive == powerWires.size() && cablesAlive == zeroTickCables.size()) {
            pass("T4_ADAPTIVE_POWER", "IV 8192V 注入万用线路：LV/HV/IV 机器各自按额定电压收电，经原版超导线转送与"
                + "经原版 LV 锡线缆分支均正常，无机器爆炸、无线缆烧毁: " + details);
        } else {
            fail("T4_ADAPTIVE_POWER", "powered=" + powered + "/" + powerMachines.size() + ", gtWiresAlive=" + wiresAlive + "/"
                + powerWires.size() + ", universalAlive=" + cablesAlive + "/" + zeroTickCables.size() + " " + details);
        }
    }

    // ==================== T8：混接不同电压等级时烧掉低等级线缆 ====================

    private void setupT8MixedTier(WorldServer world) {
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox + 10, y = oy, z = oz + 10;
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X1, 1), x, y, z, null);
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.LuV, CableSize.X1, 1), x + 1, y, z, null);
        mixedLow = new int[] { x, y, z };
        mixedHigh = new int[] { x + 1, y, z };
        cable(world, x, y, z).connect(ForgeDirection.EAST);
    }

    private void verifyT8MixedTier(WorldServer world) {
        boolean lowGone = cable(world, mixedLow[0], mixedLow[1], mixedLow[2]) == null;
        boolean highAlive = cable(world, mixedHigh[0], mixedHigh[1], mixedHigh[2]) != null;
        if (lowGone && highAlive) pass("T8_MIXED_TIER_BURN", "IV 与 LuV 万用线缆相连后 IV 一侧烧毁，LuV 保留");
        else fail("T8_MIXED_TIER_BURN", "lowGone=" + lowGone + ", highAlive=" + highAlive);
    }

    // ==================== T13：0 tick ====================

    private int countTicking(WorldServer world, List<int[]> positions) {
        int ticking = 0;
        for (int[] p : positions) {
            TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
            if (te != null && world.loadedTileEntityList.contains(te)) ticking++;
        }
        return ticking;
    }

    /** 在 T3 点击前调用：T4 供电线路、T5 ME 线路与 T3 两格线缆都应已休眠。 */
    private void checkT13Asleep(WorldServer world) {
        for (int i = 0; i < 10; i++) zeroTickCables.add(new int[] { wiredEntry[0] + i, wiredEntry[1], wiredEntry[2] });
        zeroTickCables.add(new int[] { ox, oy, oz - 3 });
        zeroTickCables.add(new int[] { ox + 1, oy, oz - 3 });
        t13TickingBeforeClick = countTicking(world, zeroTickCables);
    }

    private void verifyT13ZeroTick(WorldServer world) {
        int tickingNow = countTicking(world, zeroTickCables);
        String msg = String.format("初始化后仍在 tick 的线缆 %d/%d，剪线钳点击后被唤醒=%s，事后仍在 tick 的线缆 %d/%d",
            t13TickingBeforeClick, zeroTickCables.size(), t13WokeOnClick, tickingNow, zeroTickCables.size());
        if (t13TickingBeforeClick == 0 && t13WokeOnClick && tickingNow == 0) pass("T13_ZERO_TICK", msg);
        else fail("T13_ZERO_TICK", msg);
    }

    // ==================== T5：AE2 整条线缆只占 1 个上游频道 ====================

    private void setupT5Wired(WorldServer world) {
        wiredInterfaces.clear();
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox, y = oy + 5, z = oz + 25;
        placeGTOrAEBlock(world, fp, AEApi.instance().definitions().blocks().creativeEnergyController().maybeStack(1).orNull(),
            x, y, z, null);
        ItemStack iface = AEApi.instance().definitions().blocks().iface().maybeStack(1).orNull();
        placeGTOrAEBlock(world, fp, iface.copy(), x + 1, y, z, null);
        wiredRelay = new int[] { x + 1, y, z };
        wiredEntry = new int[] { x + 2, y, z };
        buildInterfaceLine(world, fp, x + 2, y, z, wiredInterfaces);
    }

    /** 从 (x,y,z) 向东铺 10 格万用线缆，每格上下南北各挂 1 台 ME 接口，共 40 台，首格向西接入。 */
    private static void buildInterfaceLine(WorldServer world, FakePlayer fp, int x, int y, int z, List<int[]> out) {
        ItemStack iface = AEApi.instance().definitions().blocks().iface().maybeStack(1).orNull();
        ForgeDirection[] dirs = { ForgeDirection.UP, ForgeDirection.DOWN, ForgeDirection.NORTH, ForgeDirection.SOUTH };
        for (int i = 0; i < 10; i++) {
            int cx = x + i;
            for (ForgeDirection dir : dirs) {
                placeGTOrAEBlock(world, fp, iface.copy(), cx + dir.offsetX, y + dir.offsetY, z + dir.offsetZ, null);
                out.add(new int[] { cx + dir.offsetX, y + dir.offsetY, z + dir.offsetZ });
            }
            placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X16, 1), cx, y, z, null);
        }
        for (int i = 0; i < 10; i++) {
            MTEUniversalCable c = cable(world, x + i, y, z);
            c.connect(ForgeDirection.WEST);
            for (ForgeDirection dir : dirs) c.connect(dir);
        }
    }

    private void verifyT5Wired(WorldServer world) {
        int online = countOnline(world, wiredInterfaces);
        int relayUsed = usedChannels(world.getTileEntity(wiredRelay[0], wiredRelay[1], wiredRelay[2]));
        TileEntity entryTe = world.getTileEntity(wiredEntry[0], wiredEntry[1], wiredEntry[2]);
        int entryUsed = usedChannels(entryTe);
        MTEUniversalCable entry = cable(world, wiredEntry[0], wiredEntry[1], wiredEntry[2]);
        int hosted = entry == null ? -1 : entry.getHostedAEDeviceCount();
        String msg = String.format("online=%d/40, relayUsed=%d(期望 2), entryUsed=%d(期望 1), hosted=%d(期望 40)",
            online, relayUsed, entryUsed, hosted);
        if (online == 40 && relayUsed == 2 && entryUsed == 1 && hosted == 40) pass("T5_AE2_SINGLE_CHANNEL", msg);
        else fail("T5_AE2_SINGLE_CHANNEL", msg);
    }

    private static int countOnline(WorldServer world, List<int[]> positions) {
        int online = 0;
        for (int[] p : positions) {
            if (world.getTileEntity(p[0], p[1], p[2]) instanceof IGridHost host) {
                IGridNode node = host.getGridNode(ForgeDirection.UNKNOWN);
                if (node != null && node.isActive() && node.meetsChannelRequirements()) online++;
            }
        }
        return online;
    }

    private static int usedChannels(TileEntity te) {
        if (te instanceof IGridHost host && host.getGridNode(ForgeDirection.UNKNOWN) instanceof GridNode node) {
            return node.getUsedChannels();
        }
        return -1;
    }

    // ==================== T9/T10：无线收发器 ====================

    /** 旧 1x → 无线 → 旧 1x 与正式线混接 → 64 台真实 IV 机器，每台只接受 1A。 */
    private void setupHighCurrent(WorldServer world) {
        var fp = FakePlayerFactory.getMinecraft(world);
        int hub = highCurrent.chunkPosX, y = highCurrent.chunkPosY, z = highCurrent.chunkPosZ;
        var source = placeTransceiver(world, new int[] { hub, y, z });
        source.bindOrCreateByName("FieldTest-64A", fp);
        var remote = placeTransceiver(world, new int[] { hub + 6, y, z });
        remote.bindToChannel(source.getChannelId(), "FieldTest-64A");
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, CableSize.X1, 1), hub - 1, y, z, null);
        cable(world, hub - 1, y, z).connect(ForgeDirection.EAST);
        for (int i = 0; i < 64; i++) {
            int x = hub + 7 + i;
            placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.IV, i == 0 ? CableSize.X1 : UniversalCables.STANDARD, 1), x, y, z, null);
            placeGTOrAEBlock(world, fp, ItemList.Machine_IV_Macerator.get(1L), x, y + 1, z, ForgeDirection.SOUTH);
            cable(world, x, y, z).connect(ForgeDirection.WEST);
            cable(world, x, y, z).connect(ForgeDirection.UP);
        }
    }

    private void checkHighCurrent(WorldServer world) {
        int hub = highCurrent.chunkPosX, y = highCurrent.chunkPosY, z = highCurrent.chunkPosZ;
        var entry = cable(world, hub - 1, y, z);
        var exit = cable(world, hub + 7, y, z);
        var wireless = (TileEntityWirelessTransceiver) world.getTileEntity(hub, y, z);
        var grid = entry.gridEndpoint();
        long demand = grid.getDemandedEU(8192L * 1024);
        long amps = entry.injectEnergyUnits(ForgeDirection.UNKNOWN, 8192, 1024);
        // 收发器本身有 AE 待机用电。计算同一 tick 内 ME 的实际缺口变化及各段整包结余。
        long me = demand - grid.getDemandedEU(8192L * 1024);
        long residual = entry.getEnergyNetwork().getResidualEU() + exit.getEnergyNetwork().getResidualEU()
            + wireless.getWirelessEnergyNetwork().getResidualEU();
        int powered = 0;
        for (int i = 0; i < 64; i++) {
            if (world.getTileEntity(hub + 7 + i, y + 1, z) instanceof IBasicEnergyContainer machine
                && machine.getStoredEU() == 8192) powered++;
        }
        String detail = "供给 1024A，源端扣 " + amps + "A，跨无线实收 8192 EU 的机器 " + powered
            + "/64，ME 缺口减少 " + me + " EU，整包结余 " + residual + " EU";
        if (powered == 64 && amps * 8192 == powered * 8192L + me + residual) pass("T33_WIRELESS_64A", detail);
        else fail("T33_WIRELESS_64A", detail);
    }

    private void verifyWirelessChannel(WorldServer world) {
        var tile = (TileEntityWirelessTransceiver) world.getTileEntity(highCurrent.chunkPosX, highCurrent.chunkPosY,
            highCurrent.chunkPosZ);
        var channel = com.gtnh.universalcable.wireless.WirelessNetworkStorage.get().getChannel(tile.getChannelId());
        if (!openedWireless || !TEST_CHANNEL.equals(tile.getChannelName()) || channel == null
            || !TEST_CHANNEL.equals(channel.name) || !channel.isPublic) {
            throw new AssertionError("重开回显=" + openedWireless + ", 服务端频道=" + tile.getChannelName()
                + ", 公开=" + (channel != null && channel.isPublic));
        }
        pass("T38_WIRELESS_GUI", "切换公开、输入中文频道名并回车，重开界面与服务端频道一致");
    }

    private void openWireless(WorldServer world) {
        var viewer = (EntityPlayerMP) world.playerEntities.get(0);
        int x = highCurrent.chunkPosX, y = highCurrent.chunkPosY, z = highCurrent.chunkPosZ;
        viewer.playerNetServerHandler.setPlayerLocation(x + .5, y - 1, z + 3, 180, 0);
        CommonProxy.BLOCK_WIRELESS_TRANSCEIVER.onBlockActivated(world, x, y, z, viewer,
            ForgeDirection.SOUTH.ordinal(), .5F, .5F, 1F);
    }

    private void setupT9Wireless(WorldServer world) {
        wirelessInterfaces.clear();
        wirelessMachines.clear();
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        wirelessHub = new int[] { ox, oy + 10, oz + 45 };
        wirelessNodeB = new int[] { ox + 32, oy + 10, oz + 45 };
        wirelessNodeC = new int[] { ox + 64, oy + 10, oz + 45 };

        placeGTOrAEBlock(world, fp, AEApi.instance().definitions().blocks().creativeEnergyController().maybeStack(1).orNull(),
            wirelessHub[0] - 1, wirelessHub[1], wirelessHub[2], null);
        TileEntityWirelessTransceiver hub = placeTransceiver(world, wirelessHub);
        hub.bindOrCreateByName("FieldTest-Main", fp);
        wirelessChannelId = hub.getChannelId();

        ItemList[] machines = { ItemList.Machine_LV_Macerator, ItemList.Machine_HV_Macerator, ItemList.Machine_IV_Macerator };
        ForgeDirection[] dirs = { ForgeDirection.UP, ForgeDirection.DOWN, ForgeDirection.EAST };
        for (int i = 0; i < machines.length; i++) {
            int[] p = { wirelessNodeB[0] + dirs[i].offsetX, wirelessNodeB[1] + dirs[i].offsetY, wirelessNodeB[2] + dirs[i].offsetZ };
            placeGTOrAEBlock(world, fp, machines[i].get(1L), p[0], p[1], p[2], ForgeDirection.SOUTH);
            wirelessMachines.add(p);
        }
        TileEntityWirelessTransceiver nodeB = placeTransceiver(world, wirelessNodeB);
        nodeB.bindToChannel(wirelessChannelId, "FieldTest-Main");
        nodeB.onNeighborTileChanged();

        TileEntityWirelessTransceiver nodeC = placeTransceiver(world, wirelessNodeC);
        nodeC.bindToChannel(wirelessChannelId, "FieldTest-Main");
        buildInterfaceLine(world, fp, wirelessNodeC[0] + 1, wirelessNodeC[1], wirelessNodeC[2], wirelessInterfaces);
    }

    private static TileEntityWirelessTransceiver placeTransceiver(WorldServer world, int[] p) {
        ensureChunkLoaded(world, p[0], p[2]);
        world.setBlock(p[0], p[1], p[2], CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, CableTier.IV.ordinal(), 3);
        return (TileEntityWirelessTransceiver) world.getTileEntity(p[0], p[1], p[2]);
    }

    private void verifyT9Wireless(WorldServer world) {
        int powered = 0;
        StringBuilder info = new StringBuilder();
        for (int[] p : wirelessMachines) {
            if (world.getTileEntity(p[0], p[1], p[2]) instanceof IBasicEnergyContainer c) {
                info.append(String.format("(inV=%d,EU=%d) ", c.getInputVoltage(), c.getStoredEU()));
                if (c.getStoredEU() > 0) powered++;
            }
        }
        int online = countOnline(world, wirelessInterfaces);
        if (powered == 3 && online == 40) {
            pass("T9_WIRELESS_ONE_TO_MANY", "跨 64 格无线：3/3 台 GT 机器通电 " + info + "，经万用线缆挂载的 40/40 台 ME 接口在线");
        } else {
            fail("T9_WIRELESS_ONE_TO_MANY", "powered=" + powered + "/3 " + info + ", online=" + online + "/40");
        }
    }

    private void triggerT10HubRebuild(WorldServer world) {
        world.setBlockToAir(wirelessHub[0], wirelessHub[1], wirelessHub[2]);
        placeTransceiver(world, wirelessHub).bindToChannel(wirelessChannelId, "FieldTest-Main");
    }

    private void verifyT10HubRecovery(WorldServer world) {
        int online = countOnline(world, wirelessInterfaces);
        if (online == 40) pass("T10_WIRELESS_HUB_RECOVERY", "Hub 拆除重建后 40/40 台 ME 接口恢复在线");
        else fail("T10_WIRELESS_HUB_RECOVERY", "online=" + online + "/40");
    }

    // ==================== T11：退出重进存档 ====================

    private void verifyT11Rejoin(WorldServer world) {
        MTEUniversalCable entry = cable(world, wiredEntry[0], wiredEntry[1], wiredEntry[2]);
        boolean connections = entry != null && entry.isConnectedAtSide(ForgeDirection.WEST)
            && entry.isConnectedAtSide(ForgeDirection.EAST) && entry.isConnectedAtSide(ForgeDirection.UP);
        int online = countOnline(world, wiredInterfaces);
        int relayUsed = usedChannels(world.getTileEntity(wiredRelay[0], wiredRelay[1], wiredRelay[2]));
        String msg = String.format("cable=%s, connections=%s, online=%d/40, relayUsed=%d", entry != null, connections, online,
            relayUsed);
        if (connections && online == 40 && relayUsed == 2) pass("T11_REJOIN", "重进存档后线缆、连接面与 ME 网络保持：" + msg);
        else fail("T11_REJOIN", msg);
    }

    // ==================== T12：截图（客户端执行） ====================

    /** 每列同级五个历史 ID，隔列不连，背景一明一暗。 */
    private void setupGallery(WorldServer world) {
        var fp = FakePlayerFactory.getMinecraft(world);
        var viewer = (EntityPlayerMP) world.playerEntities.get(0);
        int x = gallery.chunkPosX, y = gallery.chunkPosY, z = gallery.chunkPosZ;
        for (int i = -10; i <= 23; i++) {
            for (int j = -6; j <= 10; j++) {
                world.setBlock(x + i, y + j, z - 3, j >= 2 ? Blocks.quartz_block : Blocks.coal_block);
            }
        }
        for (var tier : CableTier.VALUES) {
            int px = x + tier.ordinal();
            viewer.inventory.setInventorySlotContents(tier.ordinal() + 1, UniversalCables.stack(tier, 1));
            for (var size : CableSize.VALUES) {
                int py = y + size.ordinal();
                placeGTOrAEBlock(world, fp, UniversalCables.stack(tier, size, 1), px, py, z, null);
                if (py > y) cable(world, px, py, z).connect(ForgeDirection.DOWN);
            }
        }
        for (int i = 0; i < 4; i++) {
            placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.ZPM, 1), x + 9 + i, y + 2, z, null);
            if (i != 0) cable(world, x + 9 + i, y + 2, z).connect(ForgeDirection.WEST);
            if (i == 3) continue;
            for (int dy : new int[] { 1, -1 }) {
                if (dy < 0 && i != 1) continue;
                placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.ZPM, 1), x + 9 + i, y + 2 + dy, z, null);
                cable(world, x + 9 + i, y + 2, z).connect(dy > 0 ? ForgeDirection.UP : ForgeDirection.DOWN);
            }
        }
        var host = PartPlacement.getExistingHost(world.getTileEntity(x + 12, y + 2, z));
        var terminal = AEApi.instance().definitions().parts().terminal().maybeStack(1).get();
        if (host.addPart(terminal, ForgeDirection.EAST, fp) != ForgeDirection.EAST)
            throw new AssertionError("展台终端安装失败");
        for (int i = 0; i < 4; i++) {
            int px = x + 9 + i;
            placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.ZPM, 1), px, y, z, null);
            var segment = cable(world, px, y, z);
            segment.getBaseMetaTileEntity().setColorization((byte) (i < 2 ? 1 : 5));
            if (i > 0) segment.connect(ForgeDirection.WEST);
        }
        viewer.inventory.setInventorySlotContents(0, null);
        viewer.inventoryContainer.detectAndSendChanges();
        viewer.playerNetServerHandler.setPlayerLocation(x + 6.5, y + .88, z + 6.3, 180, 0);
    }

    private void verifyGallery(WorldServer world) {
        int x = gallery.chunkPosX, y = gallery.chunkPosY, z = gallery.chunkPosZ;
        for (var tier : CableTier.VALUES) {
            for (var size : CableSize.VALUES) {
                int px = x + tier.ordinal(), py = y + size.ordinal();
                var wire = cable(world, px, py, z);
                if (wire == null || wire.tier != tier || wire.size != size || wire.mVoltage != tier.maxVoltage)
                    throw new AssertionError("旧 ID 加载异常 " + tier + "/" + size);
                // 展台只沿 Y 轴连接。GT 的选框和实体碰撞共用这一包围盒，横截面应居中且宽 6/16 格。
                var box = world.getBlock(px, py, z).getCollisionBoundingBoxFromPool(world, px, py, z);
                if (box == null || box.minX != px + 5 / 16.0 || box.maxX != px + 11 / 16.0
                    || box.minZ != z + 5 / 16.0 || box.maxZ != z + 11 / 16.0)
                    throw new AssertionError("碰撞箱异常 " + tier + "/" + size + ": " + box);
            }
        }
        var red = cable(world, x + 10, y, z);
        var purple = cable(world, x + 11, y, z);
        if (red.getGridColor() != purple.getGridColor() && red.isConnectedAtSide(ForgeDirection.WEST)
            && purple.isConnectedAtSide(ForgeDirection.EAST) && !red.isConnectedAtSide(ForgeDirection.EAST)
            && !purple.isConnectedAtSide(ForgeDirection.WEST)) {
            pass("T36_DYE", "重进后同色相连、异色隔离，GT 染色同步到 AE2");
        } else fail("T36_DYE", "染色或连接状态异常");
        pass("T34_LEGACY_REJOIN", "40 个历史线缆 ID 重进后电压正确，碰撞箱横截面统一为 6/16 格");
    }

    private void setupScreenshot(WorldServer world) {
        FakePlayer fp = FakePlayerFactory.getMinecraft(world);
        int x = ox - 10, y = oy + 2, z = oz - 10;
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.LuV, CableSize.X8, 1), x, y, z, null);
        placeGTOrAEBlock(world, fp, UniversalCables.stack(CableTier.LuV, CableSize.X8, 1), x - 1, y, z, null);
        placeGTOrAEBlock(world, fp, GTOreDictUnificator.get(OrePrefixes.wireGt04, Materials.SuperconductorLuV, 1L),
            x + 1, y, z, null);
        cable(world, x, y, z).connect(ForgeDirection.WEST);
        cable(world, x, y, z).connect(ForgeDirection.EAST);

        EntityPlayerMP viewer = (EntityPlayerMP) world.playerEntities.get(0);
        viewer.capabilities.allowFlying = true;
        viewer.capabilities.isFlying = true;
        viewer.sendPlayerAbilities();
        viewer.inventory.setInventorySlotContents(viewer.inventory.currentItem, createTestWireCutter());
        viewer.inventoryContainer.detectAndSendChanges();
        // 站在线缆南侧 2 格、眼睛与线缆中心同高，正视北方
        world.setBlock(x, y - 2, z + 2, Blocks.glass);
        viewer.playerNetServerHandler.setPlayerLocation(x + 0.5, y - 1, z + 2.6, 180, 4);
        screenshotsDone = false;
        camera = new int[] { x, y, z };
    }

    // ==================== 工具 ====================

    private static MTEUniversalCable cable(WorldServer world, int x, int y, int z) {
        return world.getTileEntity(x, y, z) instanceof IGregTechTileEntity te
            && te.getMetaTileEntity() instanceof MTEUniversalCable c ? c : null;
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

    /** 与玩家相同的物品放置流程：在目标格下方临时垫一块石头，然后对其顶面使用物品。 */
    static void placeGTOrAEBlock(WorldServer world, FakePlayer fp, ItemStack stack, int x, int y, int z,
        ForgeDirection gtFrontFacing) {
        if (stack == null || stack.getItem() == null) return;
        ensureChunkLoaded(world, x, z);
        world.setBlockToAir(x, y, z);
        Block below = world.getBlock(x, y - 1, z);
        int belowMeta = world.getBlockMetadata(x, y - 1, z);
        boolean support = below == Blocks.air || below.isReplaceable(world, x, y - 1, z);
        if (support) world.setBlock(x, y - 1, z, Blocks.stone, 0, 2);
        stack.copy().tryPlaceItemIntoWorld(fp, world, x, y - 1, z, 1, 0.5F, 0.5F, 0.5F);
        if (support) world.setBlock(x, y - 1, z, below, belowMeta, 2);
        if (gtFrontFacing != null && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity gt) {
            gt.setFrontFacing(gtFrontFacing);
        }
    }

    private void pass(String id, String msg) {
        passedCount++;
        record("[PASS] " + id + " : " + msg, false);
    }

    private void fail(String id, String msg) {
        failedCount++;
        record("[FAIL] " + id + " : " + msg, true);
    }

    private void record(String line, boolean error) {
        reportLines.add(line);
        if (error) UniversalCableMod.LOG.error("[UC-FieldTest] {}", line);
        else UniversalCableMod.LOG.info("[UC-FieldTest] {}", line);
        sendChat(line);
    }

    private void sendChat(String msg) {
        if (notifyTarget != null) notifyTarget.addChatMessage(new ChatComponentText(msg));
    }

    private void finalizeReport() {
        String summary = String.format("=== SUMMARY: %d PASSED, %d FAILED (TOTAL %d) ===", passedCount, failedCount,
            passedCount + failedCount);
        reportLines.add(summary);
        UniversalCableMod.LOG.info("[UC-FieldTest] {}", summary);
        sendChat(summary);
        String reportPath = System.getProperty("gtnhuniversalcable.autotest.report");
        if (reportPath != null && !reportPath.trim().isEmpty()) writeReportFile(new File(reportPath));
        writeReportFile(new File("logs", "uc-fieldtest-" + new SimpleDateFormat("yyyy-MM-dd HH-mm-ss").format(new Date()) + ".log"));
        if (autoShutdownAfterRun) {
            UniversalCableMod.LOG.info("[UC-FieldTest] Auto-test finished, requesting server stop.");
            MinecraftServer server = MinecraftServer.getServer();
            if (server != null) server.initiateShutdown();
        }
    }

    private void writeReportFile(File file) {
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
                for (String line : reportLines) pw.println(line);
            }
        } catch (Exception e) {
            UniversalCableMod.LOG.error("[UC-FieldTest] Failed writing report file: " + file, e);
        }
    }
}
