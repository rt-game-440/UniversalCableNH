package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UNKNOWN;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.ae2.IUniversalPathingCache;
import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.AEApi;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.exceptions.FailedConnection;
import appeng.api.networking.pathing.IPathingGrid;
import appeng.api.util.AEColor;
import appeng.me.GridNode;
import appeng.me.pathfinding.PathingCalculation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * AE2 寻路性能基准：同样的线缆长度与设备数，万用线缆网络与原版致密线缆网络各算一次完整 PathingCalculation。
 * 原版网络里绝大多数设备拿不到频道、分配立即失败，因而它的耗时约等于 AE2 遍历这张网的固有成本；
 * 万用线缆网络全部设备在线，耗时应与之相当，说明万用线缆没有在寻路上额外放大开销。
 * 另含"万用线缆 → 原版玻璃线缆 → 12 台设备"的下游场景，用来暴露 AE2 的频道超限报错；
 * 以及 T52：在万用线缆末端挂上/拆下设备，核对走了增量更新且结果与完整重算逐节点一致。
 */
final class PathingBenchFieldTest {

    /** 线缆长度；整段须留在出生点常驻区块（中心 ±128 格）内。 */
    static final int LENGTH = 224;
    private static final ForgeDirection[] SIDES = { UP, DOWN, NORTH, SOUTH };
    private static final int ROUNDS = 7, PER_ROUND = 20, WARMUP = 60;
    private static final double MAX_RATIO = 1.5;

    private final WorldServer world;
    private final FakePlayer player;
    private final int x, y, z;

    /** (x, y, z) 为线缆首格，控制器位于 x-1；三套布局沿 Z 轴相隔 8 格。 */
    PathingBenchFieldTest(WorldServer world, int x, int y, int z) {
        this.world = world;
        this.player = FakePlayerFactory.getMinecraft(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private int universalZ() { return z; }

    private int denseZ() { return z + 8; }

    private int downstreamZ() { return z + 16; }

    void setup() {
        var defs = AEApi.instance().definitions();
        ItemStack controller = defs.blocks().creativeEnergyController().maybeStack(1).get();
        ItemStack iface = defs.blocks().iface().maybeStack(1).get();

        // 万用线缆布局：与 T5 相同的铺法，先放设备再放线缆并逐面接线
        place(controller, x - 1, universalZ());
        for (int i = 0; i < LENGTH; i++) {
            for (ForgeDirection side : SIDES) place(iface, x + i + side.offsetX, y + side.offsetY, universalZ() + side.offsetZ);
            place(UniversalCables.stack(CableTier.IV, CableSize.X1, 1), x + i, universalZ());
        }
        for (int i = 0; i < LENGTH; i++) {
            MTEUniversalCable c = cable(x + i, universalZ());
            c.connect(WEST);
            for (ForgeDirection side : SIDES) c.connect(side);
        }

        // 原版致密线缆对照：同样长度、同样设备，线缆先放、自动连接
        place(controller, x - 1, denseZ());
        ItemStack dense = defs.parts().cableDense().stack(AEColor.Transparent, 1);
        for (int i = 0; i < LENGTH; i++) place(dense, x + i, denseZ());
        for (int i = 0; i < LENGTH; i++) {
            for (ForgeDirection side : SIDES) place(iface, x + i + side.offsetX, y + side.offsetY, denseZ() + side.offsetZ);
        }

        // 下游场景：控制器 → 万用线缆 → 3 格原版玻璃线缆（各挂 4 台接口，首格承载 12 > 8 个频道）
        int dz = downstreamZ();
        place(controller, x - 1, dz);
        place(UniversalCables.stack(CableTier.IV, CableSize.X1, 1), x, dz);
        ItemStack glass = defs.parts().cableGlass().stack(AEColor.Transparent, 1);
        for (int i = 1; i <= 3; i++) place(glass, x + i, dz);
        for (int i = 1; i <= 3; i++) {
            for (ForgeDirection side : SIDES) place(iface, x + i + side.offsetX, y + side.offsetY, dz + side.offsetZ);
        }
        cable(x, dz).connect(WEST);
        cable(x, dz).connect(EAST);
    }

    /** 测量两张网的单次完整寻路耗时；返回报告文本，不达标抛出 AssertionError。 */
    String measure() {
        IGrid universal = grid(x - 1, universalZ());
        IGrid dense = grid(x - 1, denseZ());
        int devices = LENGTH * SIDES.length;
        int universalOnline = countOnline(universalZ(), LENGTH);
        int denseOnline = countOnline(denseZ(), LENGTH);
        check(universal != null && dense != null && universal != dense, "两张网未独立组网");
        check(universalOnline == devices, "万用线缆网络在线 " + universalOnline + "/" + devices);

        for (int i = 0; i < WARMUP; i++) {
            compute(universal);
            compute(dense);
        }
        double bestUniversal = Double.MAX_VALUE, bestDense = Double.MAX_VALUE;
        for (int r = 0; r < ROUNDS; r++) {
            bestUniversal = Math.min(bestUniversal, timeRound(universal));
            bestDense = Math.min(bestDense, timeRound(dense));
        }
        double ratio = bestUniversal / bestDense;
        double tickUniversal = timeRepathTick(universal), tickDense = timeRepathTick(dense);
        String detail = String.format(
            "线缆 %d 格、设备 %d 台：万用 %d 节点 %.3f ms/次（在线 %d），原版致密 %d 节点 %.3f ms/次（在线 %d），耗时比 %.2f（上限 %.1f）；"
                + "整次重算 tick（含启动事件与频道收尾）万用 %.3f ms / 致密 %.3f ms",
            LENGTH, devices, universal.getNodes().size(), bestUniversal, universalOnline, dense.getNodes().size(), bestDense,
            denseOnline, ratio, MAX_RATIO, tickUniversal, tickDense);
        check(ratio <= MAX_RATIO, detail);
        return detail;
    }

    String verifyDownstream() {
        int online = countOnline(downstreamZ(), 3, 1);
        check(online == 12, "万用线缆下游原版线缆上的设备在线 " + online + "/12");
        return "万用线缆下游接原版玻璃线缆，12/12 台接口在线（报错日志由 run_fieldtest.ps1 统计）";
    }

    // ==================== T52：增量寻路 ====================

    private static int incBefore, fullBefore;
    private static boolean incAborted;
    private static final List<String> incNotes = new ArrayList<>();

    /**
     * 跨 tick 的增量寻路对照，每步之间需隔至少 2 tick（AE 设备在放置后的下一 tick 才入网）。
     * 返回非 null 时为最终报告。
     */
    String incrementalStep(int step) {
        if (step > 0 && incAborted) {
            clearExtras();
            return null;
        }
        try {
            return runIncrementalStep(step);
        } catch (RuntimeException | AssertionError e) {
            incAborted = true;
            clearExtras();
            throw e;
        }
    }

    private String runIncrementalStep(int step) {
        IGrid grid = grid(x - 1, universalZ());
        check(grid != null, "万用线缆网络不存在");
        IUniversalPathingCache cache = (IUniversalPathingCache) grid.getCache(IPathingGrid.class);
        switch (step) {
            case 0 -> {
                incAborted = false;
                incNotes.clear();
                mark(cache);
                attach(LENGTH);
                return null;
            }
            case 1 -> {
                expect(cache, true, "末端挂上 1 台接口");
                check(online(LENGTH) == 1, "增量挂上的接口未在线");
                incNotes.add(String.format("挂上 增量 %.3f ms", cache.uc$getLastUpdateNanos() / 1e6));
                incNotes.add(compareWithFull(grid, cache));
                incNotes.add(benchLeafCycle(grid, cache));
                incNotes.add(compareWithFull(grid, cache));
                mark(cache);
                clearExtras();
                return null;
            }
            case 2 -> {
                expect(cache, true, "末端拆下 1 台接口");
                incNotes.add(String.format("拆下 增量 %.3f ms", cache.uc$getLastUpdateNanos() / 1e6));
                incNotes.add(compareWithFull(grid, cache));
                mark(cache);
                attach(LENGTH);
                attach(LENGTH + 1);
                return null;
            }
            case 3 -> {
                expect(cache, false, "末端挂上 2 台相连接口（非叶子）");
                check(online(LENGTH) == 1 && online(LENGTH + 1) == 1, "两台相连接口未全部在线");
                incNotes.add(compareWithFull(grid, cache));
                mark(cache);
                clearExtras();
                return null;
            }
            default -> {
                expect(cache, false, "末端拆下 2 台相连接口（非叶子）");
                incNotes.add(compareWithFull(grid, cache));
                clearExtras();
                return "叶子设备挂上/拆下走增量、相连设备回退完整重算，结果均与完整重算逐节点一致；" + String.join("；", incNotes);
            }
        }
    }

    private static final int CYCLE_WARMUP = 50, CYCLES = 200, FULL_TICKS = 40;

    /**
     * 热态基准：对末端那台接口反复断开/重建唯一的 AE 连接（与实际拆装走同一条节点移除、网格合并路径），
     * 分别计时每次频道更新 tick，并在同一网络上计时完整重算 tick 作对照。全部断开/重建都必须走增量。
     */
    private String benchLeafCycle(IGrid grid, IUniversalPathingCache cache) {
        IPathingGrid pg = grid.getCache(IPathingGrid.class);
        IGridNode leaf = ((IGridHost) world.getTileEntity(x + LENGTH, y, universalZ())).getGridNode(UNKNOWN);
        check(leaf != null && leaf.getConnections().size() == 1, "末端接口应只有一条连接");
        IGridConnection connection = leaf.getConnections().iterator().next();
        IGridNode parent = connection.getOtherSide(leaf);

        int incBefore = cache.uc$getIncrementalUpdates(), fullBefore = cache.uc$getFullUpdates();
        long[] detach = new long[CYCLES], attach = new long[CYCLES];
        for (int i = -CYCLE_WARMUP; i < CYCLES; i++) {
            connection.destroy();
            long start = System.nanoTime();
            pg.onUpdateTick();
            long detachNanos = System.nanoTime() - start;
            try {
                connection = AEApi.instance().createGridConnection(parent, leaf);
            } catch (FailedConnection e) {
                throw new AssertionError("重建末端连接失败：" + e.getMessage(), e);
            }
            start = System.nanoTime();
            pg.onUpdateTick();
            if (i >= 0) {
                detach[i] = detachNanos;
                attach[i] = System.nanoTime() - start;
            }
        }
        check(leaf.getGrid() == grid, "重建连接后末端接口未回到原网络");
        int inc = cache.uc$getIncrementalUpdates() - incBefore, full = cache.uc$getFullUpdates() - fullBefore;
        check(inc == 2 * (CYCLE_WARMUP + CYCLES) && full == 0,
            "热态循环应全部走增量：增量 " + inc + " 次、完整 " + full + " 次，回退原因：" + cache.uc$getFallbackReason());

        long[] fullTicks = new long[FULL_TICKS];
        for (int i = -CYCLE_WARMUP; i < FULL_TICKS; i++) {
            pg.repath();
            long start = System.nanoTime();
            pg.onUpdateTick();
            if (i >= 0) fullTicks[i] = System.nanoTime() - start;
        }
        double attachMedian = median(attach), detachMedian = median(detach), fullMedian = median(fullTicks);
        return String.format("热态 %d 次中位：挂上 %.4f ms、拆下 %.4f ms，完整重算 %.3f ms（加速 %.0f×）", CYCLES, attachMedian,
            detachMedian, fullMedian, fullMedian / Math.max(attachMedian, detachMedian));
    }

    private static double median(long[] nanos) {
        long[] sorted = nanos.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2] / 1e6;
    }

    private void attach(int offset) {
        place(AEApi.instance().definitions().blocks().iface().maybeStack(1).get(), x + offset, universalZ());
        cable(x + LENGTH - 1, universalZ()).connect(EAST);
    }

    private void clearExtras() {
        world.setBlockToAir(x + LENGTH, y, universalZ());
        world.setBlockToAir(x + LENGTH + 1, y, universalZ());
    }

    private int online(int offset) {
        if (!(world.getTileEntity(x + offset, y, universalZ()) instanceof IGridHost host)) return 0;
        IGridNode node = host.getGridNode(UNKNOWN);
        return node != null && node.isActive() && node.meetsChannelRequirements() ? 1 : 0;
    }

    private static void mark(IUniversalPathingCache cache) {
        incBefore = cache.uc$getIncrementalUpdates();
        fullBefore = cache.uc$getFullUpdates();
    }

    private static void expect(IUniversalPathingCache cache, boolean incremental, String what) {
        int inc = cache.uc$getIncrementalUpdates() - incBefore, full = cache.uc$getFullUpdates() - fullBefore;
        boolean ok = incremental ? inc == 1 && full == 0 : inc == 0 && full >= 1;
        check(ok, what + "：期望" + (incremental ? "仅 1 次增量更新" : "回退完整重算") + "，实际增量 " + inc + " 次、完整 " + full
            + " 次，回退原因：" + cache.uc$getFallbackReason());
    }

    /** 记录当前（增量得到的）频道状态，强制完整重算后逐节点、逐连接比对，并比对总数与万用组设备计数。 */
    private String compareWithFull(IGrid grid, IUniversalPathingCache cache) {
        Map<Object, Integer> before = snapshot(grid);
        int inUse = cache.uc$getChannelsInUse(), byBlocks = cache.uc$getChannelsByBlocks();
        int devices = cable(x, universalZ()).getHostedAEDeviceCount();

        IPathingGrid pg = grid.getCache(IPathingGrid.class);
        pg.repath();
        pg.onUpdateTick();
        Map<Object, Integer> after = snapshot(grid);
        int fullDevices = cable(x, universalZ()).getHostedAEDeviceCount();

        List<String> diffs = new ArrayList<>();
        if (before.size() != after.size()) diffs.add("条目数 " + before.size() + " vs " + after.size());
        for (Map.Entry<Object, Integer> e : after.entrySet()) {
            Integer mine = before.get(e.getKey());
            if (!e.getValue().equals(mine) && diffs.size() < 4) diffs.add(e.getKey() + " 增量=" + mine + " 完整=" + e.getValue());
        }
        if (inUse != cache.uc$getChannelsInUse()) diffs.add("channelsInUse " + inUse + " vs " + cache.uc$getChannelsInUse());
        if (byBlocks != cache.uc$getChannelsByBlocks()) diffs.add("channelsByBlocks " + byBlocks + " vs " + cache.uc$getChannelsByBlocks());
        if (devices != fullDevices) diffs.add("组设备数 " + devices + " vs " + fullDevices);
        check(diffs.isEmpty(), "增量结果与完整重算不一致：" + String.join("；", diffs));
        return String.format("比对 %d 项一致（频道 %d、组设备 %d，完整重算 %.3f ms）", after.size(), inUse, devices,
            cache.uc$getLastUpdateNanos() / 1e6);
    }

    private static Map<Object, Integer> snapshot(IGrid grid) {
        Map<Object, Integer> state = new IdentityHashMap<>();
        for (IGridNode node : grid.getNodes()) {
            state.put(node, ((GridNode) node).usedChannels());
            for (IGridConnection connection : node.getConnections()) state.put(connection, connection.getUsedChannels());
        }
        return state;
    }

    /** 从远端往近端拆，避免中途切断造成大网反复分裂。 */
    void teardown() {
        for (int lane : new int[] { universalZ(), denseZ() }) {
            for (int i = LENGTH - 1; i >= 0; i--) clearColumn(x + i, lane);
            world.setBlockToAir(x - 1, y, lane);
        }
        for (int i = 3; i >= 0; i--) clearColumn(x + i, downstreamZ());
        world.setBlockToAir(x - 1, y, downstreamZ());
    }

    private void clearColumn(int cx, int lane) {
        for (ForgeDirection side : SIDES) world.setBlockToAir(cx + side.offsetX, y + side.offsetY, lane + side.offsetZ);
        world.setBlockToAir(cx, y, lane);
    }

    private static void compute(IGrid grid) {
        new PathingCalculation(grid).compute();
    }

    private static double timeRound(IGrid grid) {
        long start = System.nanoTime();
        for (int i = 0; i < PER_ROUND; i++) compute(grid);
        return (System.nanoTime() - start) / 1e6 / PER_ROUND;
    }

    /** 完整的一次重算 tick：PathingCalculation + 启动事件 + ChannelFinalizer 全网遍历。 */
    private static double timeRepathTick(IGrid grid) {
        IPathingGrid pg = grid.getCache(IPathingGrid.class);
        for (int i = 0; i < WARMUP; i++) repathTick(pg);
        double best = Double.MAX_VALUE;
        for (int r = 0; r < ROUNDS; r++) {
            long start = System.nanoTime();
            for (int i = 0; i < PER_ROUND; i++) repathTick(pg);
            best = Math.min(best, (System.nanoTime() - start) / 1e6 / PER_ROUND);
        }
        return best;
    }

    private static void repathTick(IPathingGrid pg) {
        pg.repath();
        pg.onUpdateTick();
    }

    private int countOnline(int lane, int length) {
        return countOnline(lane, length, 0);
    }

    private int countOnline(int lane, int length, int from) {
        int online = 0;
        for (int i = from; i < from + length; i++) {
            for (ForgeDirection side : SIDES) {
                if (world.getTileEntity(x + i + side.offsetX, y + side.offsetY, lane + side.offsetZ) instanceof IGridHost host) {
                    IGridNode node = host.getGridNode(UNKNOWN);
                    if (node != null && node.isActive() && node.meetsChannelRequirements()) online++;
                }
            }
        }
        return online;
    }

    private IGrid grid(int gx, int gz) {
        if (!(world.getTileEntity(gx, y, gz) instanceof IGridHost host)) return null;
        IGridNode node = host.getGridNode(UNKNOWN);
        return node == null ? null : node.getGrid();
    }

    private MTEUniversalCable cable(int cx, int cz) {
        return (MTEUniversalCable) ((IGregTechTileEntity) world.getTileEntity(cx, y, cz)).getMetaTileEntity();
    }

    private void place(ItemStack stack, int px, int pz) {
        place(stack, px, y, pz);
    }

    private void place(ItemStack stack, int px, int py, int pz) {
        FieldTestRunner.placeGTOrAEBlock(world, player, stack.copy(), px, py, pz, null);
    }

    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }
}
