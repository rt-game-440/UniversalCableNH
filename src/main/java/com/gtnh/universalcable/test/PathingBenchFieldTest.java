package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UNKNOWN;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;

import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.AEApi;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.util.AEColor;
import appeng.me.pathfinding.PathingCalculation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * AE2 寻路性能基准：同样的线缆长度与设备数，万用线缆网络与原版致密线缆网络各算一次完整 PathingCalculation。
 * 原版网络里绝大多数设备拿不到频道、分配立即失败，因而它的耗时约等于 AE2 遍历这张网的固有成本；
 * 万用线缆网络全部设备在线，耗时应与之相当，说明万用线缆没有在寻路上额外放大开销。
 * 另含"万用线缆 → 原版玻璃线缆 → 12 台设备"的下游场景，用来暴露 AE2 的频道超限报错。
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
        String detail = String.format(
            "线缆 %d 格、设备 %d 台：万用 %d 节点 %.3f ms/次（在线 %d），原版致密 %d 节点 %.3f ms/次（在线 %d），耗时比 %.2f（上限 %.1f）",
            LENGTH, devices, universal.getNodes().size(), bestUniversal, universalOnline, dense.getNodes().size(), bestDense,
            denseOnline, ratio, MAX_RATIO);
        check(ratio <= MAX_RATIO, detail);
        return detail;
    }

    String verifyDownstream() {
        int online = countOnline(downstreamZ(), 3, 1);
        check(online == 12, "万用线缆下游原版线缆上的设备在线 " + online + "/12");
        return "万用线缆下游接原版玻璃线缆，12/12 台接口在线（报错日志由 run_fieldtest.ps1 统计）";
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
