package com.gtnh.universalcable.client;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraftforge.client.event.RenderWorldLastEvent;

import com.gtnh.universalcable.ae2.CablePartHost;
import com.gtnh.universalcable.ae2.CableParts;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** 不为所有 GT 管道注册 TESR；只绘制同步包中声明需要动态绘制的面板。 */
public final class PartRenderer {

    private static final Set<CableParts> dynamic = Collections.newSetFromMap(new WeakHashMap<>());

    public static void track(CableParts parts) {
        if (parts.isRequiresDynamicRender()) dynamic.add(parts);
        else dynamic.remove(parts);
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
