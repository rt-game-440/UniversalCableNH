package com.gtnh.universalcable.client;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.ae2.CablePartHost;
import com.gtnh.universalcable.ae2.CableParts;
import com.gtnh.universalcable.cable.MTEUniversalCable;

import appeng.api.networking.IGridHost;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.render.ISBRWorldContext;

/** 不为所有 GT 管道注册 TESR；只绘制同步包中声明需要动态绘制的面板。 */
public final class PartRenderer {

    private static final Set<CableParts> dynamic = Collections.newSetFromMap(new WeakHashMap<>());

    public static void track(CableParts parts) {
        if (parts.isRequiresDynamicRender()) dynamic.add(parts);
        else dynamic.remove(parts);
    }

    /** 原生 ME 线由中心件绘制短接头；这里用 GT 绝缘层补齐细线与面板之间的空隙。 */
    public static void renderStubs(MTEUniversalCable cable, CableParts parts, ISBRWorldContext ctx) {
        double radius = cable.size.thickness / 2;
        var base = cable.getBaseMetaTileEntity();
        for (var side : ForgeDirection.VALID_DIRECTIONS) {
            var part = parts.getPart(side);
            if (!(part instanceof IGridHost)) continue;
            double end = .5 - part.cableConnectionRenderTo() / 16.0;
            if (end <= radius) continue;
            var texture = cable.getTexture(base, side, 0, base.getColorization(), false, false);
            int x = side.offsetX, y = side.offsetY, z = side.offsetZ;
            ctx.getRenderBlocks().setRenderBounds(
                lower(x, radius, end), lower(y, radius, end), lower(z, radius, end),
                1 - lower(-x, radius, end), 1 - lower(-y, radius, end), 1 - lower(-z, radius, end));
            if (x == 0) {
                ctx.renderNegativeXFacing(texture);
                ctx.renderPositiveXFacing(texture);
            }
            if (y == 0) {
                ctx.renderNegativeYFacing(texture);
                ctx.renderPositiveYFacing(texture);
            }
            if (z == 0) {
                ctx.renderNegativeZFacing(texture);
                ctx.renderPositiveZFacing(texture);
            }
        }
        ctx.setRenderBoundsFromBlock();
    }

    private static double lower(int offset, double radius, double end) {
        return offset == 0 ? .375 : offset > 0 ? .5 + radius : .5 - end;
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        var mc = Minecraft.getMinecraft();
        if (mc.renderViewEntity == null) return;
        var it = dynamic.iterator();
        while (it.hasNext()) {
            CableParts parts = it.next();
            var tile = parts.getTile();
            if (tile == null || tile.isInvalid() || tile.getWorldObj() != mc.theWorld
                || ((CablePartHost) tile).uc$parts() != parts) {
                it.remove();
                continue;
            }
            if (tile.getDistanceFrom(mc.renderViewEntity.posX, mc.renderViewEntity.posY, mc.renderViewEntity.posZ) <= 900) {
                parts.renderDynamic(tile.xCoord - TileEntityRendererDispatcher.staticPlayerX,
                    tile.yCoord - TileEntityRendererDispatcher.staticPlayerY, tile.zCoord - TileEntityRendererDispatcher.staticPlayerZ);
            }
        }
    }
}
