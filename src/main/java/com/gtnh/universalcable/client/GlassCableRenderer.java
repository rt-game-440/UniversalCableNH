package com.gtnh.universalcable.client;

import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.networking.IGridHost;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.api.enums.Dyes;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.render.ISBRContext;
import gregtech.api.render.ISBRInventoryContext;
import gregtech.api.render.ISBRWorldContext;
import gregtech.api.render.TextureFactory;

/** 按 GT 区块渲染通道分别烘焙彩芯和透明管壁，绝不借用碰撞尺寸。 */
public final class GlassCableRenderer {

    private enum Icon implements IIconContainer {
        CORE_H(0), CORE_V(0), CORE_END(0), CORE_JOIN(0),
        GLASS_H(1), GLASS_V(1), GLASS_END(1), GLASS_JOIN(1);

        private final int renderPass;

        Icon(int renderPass) {
            this.renderPass = renderPass;
        }

        private IIcon icon;

        @Override
        public IIcon getIcon() { return icon; }

        @Override
        public IIcon getOverlayIcon() { return null; }

        @Override
        public int getRenderIconPass() { return renderPass; }

        @Override
        public ResourceLocation getTextureFile() { return TextureMap.locationBlocksTexture; }
    }

    private static final Layer[] CORES = new Layer[CableTier.VALUES.length];
    private static final Layer[] SHELLS = new Layer[17];

    @SubscribeEvent
    public void stitch(TextureStitchEvent.Pre event) {
        if (event.map.getTextureType() != 0) return;
        for (Icon icon : Icon.values()) {
            icon.icon = event.map.registerIcon("gtnhuniversalcable:cable_" + icon.name().toLowerCase(java.util.Locale.ROOT));
        }
        for (CableTier tier : CableTier.VALUES) {
            int rgb = tier.colorRgb;
            CORES[tier.ordinal()] = new Layer(1.0 / 16, Icon.CORE_H, Icon.CORE_V, Icon.CORE_END, Icon.CORE_JOIN,
                new short[] { (short) (rgb >> 16), (short) (rgb >> 8 & 255), (short) (rgb & 255), 0 });
        }
        for (int i = -1; i < 16; i++) {
            short[] tint = Dyes.getModulation(i, new short[] { 255, 255, 255, 0 });
            SHELLS[i + 1] = new Layer(2.0 / 16, Icon.GLASS_H, Icon.GLASS_V, Icon.GLASS_END, Icon.GLASS_JOIN, tint);
        }
    }

    public static void world(ISBRWorldContext ctx, MTEUniversalCable cable) {
        if (ctx.canRenderInPass(pass -> pass == 0)) CORES[cable.tier.ordinal()].pipe(ctx, cable);
        if (ctx.canRenderInPass(pass -> pass == 1)) {
            int dye = cable.getBaseMetaTileEntity().getColorization();
            SHELLS[dye >= 0 && dye < 16 ? dye + 1 : 0].pipe(ctx, cable);
        }
        ctx.setRenderBoundsFromBlock();
    }

    public static void inventory(ISBRInventoryContext ctx, CableTier tier) {
        CORES[tier.ordinal()].item(ctx);
        SHELLS[0].item(ctx);
        ctx.setRenderBoundsFromBlock();
    }

    private static final class Layer {
        private final double radius;
        private final ITexture[] horizontal, vertical, end, join;

        Layer(double radius, Icon h, Icon v, Icon cap, Icon center, short[] tint) {
            this.radius = radius;
            horizontal = new ITexture[] { TextureFactory.of(h, tint) };
            vertical = new ITexture[] { TextureFactory.of(v, tint) };
            end = new ITexture[] { TextureFactory.of(cap, tint) };
            join = new ITexture[] { TextureFactory.of(center, tint) };
        }

        void item(ISBRContext ctx) {
            double a = .5 - radius, b = .5 + radius;
            ctx.getRenderBlocks().setRenderBounds(0, a, a, 1, b, b);
            for (var face : ForgeDirection.VALID_DIRECTIONS) {
                face(ctx, face, face.offsetX == 0 ? horizontal : end);
            }
        }

        void pipe(ISBRContext ctx, MTEUniversalCable cable) {
            int open = 0;
            for (var dir : ForgeDirection.VALID_DIRECTIONS) {
                double length = cable.isConnectedAtSide(dir) ? .5 : 0;
                if (length == 0 && cable.parts() != null) {
                    var part = cable.parts().getPart(dir);
                    if (part instanceof IGridHost) length = .5 - part.cableConnectionRenderTo() / 16.0;
                }
                if (length <= radius) continue;
                open |= dir.flag;
                int x = dir.offsetX, y = dir.offsetY, z = dir.offsetZ;
                ctx.getRenderBlocks().setRenderBounds(lower(x, length), lower(y, length), lower(z, length),
                    1 - lower(-x, length), 1 - lower(-y, length), 1 - lower(-z, length));
                for (var side : ForgeDirection.VALID_DIRECTIONS) {
                    if (side == dir || side == dir.getOpposite()) continue;
                    face(ctx, side, x != 0 || (z != 0 && side.offsetX != 0) ? horizontal : vertical);
                }
            }
            // 仅补中心外露面，直段 UV 沿轴连续，交汇处不叠透明内壁。
            double a = .5 - radius, b = .5 + radius;
            ctx.getRenderBlocks().setRenderBounds(a, a, a, b, b, b);
            for (var side : ForgeDirection.VALID_DIRECTIONS) {
                if ((open & side.flag) != 0) continue;
                ForgeDirection u = side.offsetX != 0 ? ForgeDirection.SOUTH : ForgeDirection.EAST;
                ForgeDirection v = side.offsetY != 0 ? ForgeDirection.SOUTH : ForgeDirection.UP;
                boolean alongU = (open & (u.flag | u.getOpposite().flag)) != 0;
                boolean alongV = (open & (v.flag | v.getOpposite().flag)) != 0;
                if (alongU && alongV) {
                    // 弯角、三通按四个象限延伸高光，只在没有相邻管段的边缘封口。
                    quadrant(ctx, side, open, u, v);
                    quadrant(ctx, side, open, u.getOpposite(), v);
                    quadrant(ctx, side, open, u, v.getOpposite());
                    quadrant(ctx, side, open, u.getOpposite(), v.getOpposite());
                    ctx.getRenderBlocks().setRenderBounds(a, a, a, b, b, b);
                } else {
                    face(ctx, side, alongU ? horizontal : alongV ? vertical : end);
                }
            }
        }

        private void quadrant(ISBRContext ctx, ForgeDirection side, int open, ForgeDirection u, ForgeDirection v) {
            int x = u.offsetX + v.offsetX, y = u.offsetY + v.offsetY, z = u.offsetZ + v.offsetZ;
            ctx.getRenderBlocks().setRenderBounds(lowerQuarter(x), lowerQuarter(y), lowerQuarter(z),
                1 - lowerQuarter(-x), 1 - lowerQuarter(-y), 1 - lowerQuarter(-z));
            boolean horizontalOpen = (open & u.flag) != 0;
            boolean verticalOpen = (open & v.flag) != 0;
            face(ctx, side, horizontalOpen ? (verticalOpen ? join : horizontal) : (verticalOpen ? vertical : end));
        }

        private double lowerQuarter(int offset) {
            return offset > 0 ? .5 : .5 - radius;
        }

        private double lower(int offset, double length) {
            return offset == 0 ? .5 - radius : offset > 0 ? .5 + radius : .5 - length;
        }

        private static void face(ISBRContext ctx, ForgeDirection side, ITexture[] texture) {
            switch (side) {
                case DOWN -> ctx.renderNegativeYFacing(texture);
                case UP -> ctx.renderPositiveYFacing(texture);
                case NORTH -> ctx.renderNegativeZFacing(texture);
                case SOUTH -> ctx.renderPositiveZFacing(texture);
                case WEST -> ctx.renderNegativeXFacing(texture);
                case EAST -> ctx.renderPositiveXFacing(texture);
                default -> {}
            }
        }
    }
}
