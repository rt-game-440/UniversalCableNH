package com.gtnh.universalcable.client;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.block.BlockUniversalCable;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 纯静态区块网格渲染器（无 TESR）：
 * 与 GTNH 2.9 Angelica 2.x 静态批处理完全兼容，堆叠数万根线缆依然保持高帧率。
 */
@SideOnly(Side.CLIENT)
public class UniversalCableRenderer implements ISimpleBlockRenderingHandler {

    @Override
    public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        if (!(block instanceof BlockUniversalCable cableBlock)) return;
        CableSize size = CableSize.fromOrdinal(metadata);
        CableTier tier = cableBlock.getTier();
        float t = size.thickness;
        float min = 0.5F - t / 2.0F;
        float max = 0.5F + t / 2.0F;

        setColorGL(tier.colorRgb);
        renderer.setRenderBounds(min, 0.0F, min, max, 1.0F, max);
        renderStandardInvCube(block, metadata, renderer);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
        RenderBlocks renderer) {
        if (!(block instanceof BlockUniversalCable cableBlock)) return false;
        int meta = world.getBlockMetadata(x, y, z);
        CableSize size = CableSize.fromOrdinal(meta);
        CableTier tier = cableBlock.getTier();

        float t = size.thickness;
        float min = 0.5F - t / 2.0F;
        float max = 0.5F + t / 2.0F;

        float r = ((tier.colorRgb >> 16) & 0xFF) / 255.0F;
        float g = ((tier.colorRgb >> 8) & 0xFF) / 255.0F;
        float b = (tier.colorRgb & 0xFF) / 255.0F;

        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileEntityUniversalCable host && host.parts() != null) {
            for (var box : host.bodyBoxes()) {
                renderer.setRenderBounds(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            appeng.client.render.BusRenderHelper.instances.get().setPass(0);
            host.parts().renderStatic(world, x, y, z);
            return true;
        }

        // 中心核心
        renderer.setRenderBounds(min, min, min, max, max, max);
        renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);

        // 各已连接臂
        if (te instanceof TileEntityUniversalCable cable) {
            if (cable.isConnectedTo(ForgeDirection.DOWN)) {
                renderer.setRenderBounds(min, 0.0F, min, max, min, max);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            if (cable.isConnectedTo(ForgeDirection.UP)) {
                renderer.setRenderBounds(min, max, min, max, 1.0F, max);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            if (cable.isConnectedTo(ForgeDirection.NORTH)) {
                renderer.setRenderBounds(min, min, 0.0F, max, max, min);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            if (cable.isConnectedTo(ForgeDirection.SOUTH)) {
                renderer.setRenderBounds(min, min, max, max, max, 1.0F);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            if (cable.isConnectedTo(ForgeDirection.WEST)) {
                renderer.setRenderBounds(0.0F, min, min, min, max, max);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
            if (cable.isConnectedTo(ForgeDirection.EAST)) {
                renderer.setRenderBounds(max, min, min, 1.0F, max, max);
                renderer.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
            }
        }
        return true;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return CommonProxy.cableRenderId;
    }

    private static void setColorGL(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        GL11.glColor4f(r, g, b, 1.0F);
    }

    private static void renderStandardInvCube(Block block, int meta, RenderBlocks renderer) {
        Tessellator t = Tessellator.instance;
        GL11.glTranslatef(-0.5F, -0.5F, -0.5F);
        t.startDrawingQuads();
        t.setNormal(0.0F, -1.0F, 0.0F);
        renderer.renderFaceYNeg(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 0, meta));
        t.setNormal(0.0F, 1.0F, 0.0F);
        renderer.renderFaceYPos(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 1, meta));
        t.setNormal(0.0F, 0.0F, -1.0F);
        renderer.renderFaceZNeg(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 2, meta));
        t.setNormal(0.0F, 0.0F, 1.0F);
        renderer.renderFaceZPos(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 3, meta));
        t.setNormal(-1.0F, 0.0F, 0.0F);
        renderer.renderFaceXNeg(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 4, meta));
        t.setNormal(1.0F, 0.0F, 0.0F);
        renderer.renderFaceXPos(block, 0.0, 0.0, 0.0, renderer.getBlockIconFromSideAndMetadata(block, 5, meta));
        t.draw();
        GL11.glTranslatef(0.5F, 0.5F, 0.5F);
    }
}
