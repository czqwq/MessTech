package com.appliedbotania.client;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import com.appliedbotania.BotaniaApplie;
import com.appliedbotania.pool.BlockFluixManaPool;
import com.appliedbotania.pool.TileFluixManaPool;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import vazkii.botania.api.mana.IPoolOverlayProvider;
import vazkii.botania.common.block.mana.BlockPool;

public final class PoolRenderer extends TileEntitySpecialRenderer implements ISimpleBlockRenderingHandler {

    // Bounds in pixels and the inward-facing side carrying the decorative texture.
    private static final int[][] PARTS = { { 0, 0, 0, 16, 1, 16, 1 }, { 0, 1, 15, 16, 8, 16, 2 },
        { 0, 1, 0, 16, 8, 1, 3 }, { 0, 1, 1, 1, 8, 15, 5 }, { 15, 1, 1, 16, 8, 15, 4 } };

    public int getRenderId() {
        return BotaniaApplie.pool.renderId;
    }

    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    public void renderInventoryBlock(Block block, int meta, int id, RenderBlocks renderer) {
        GL11.glPushMatrix();
        GL11.glTranslated(-.5, -.25, -.5);
        draw(renderer, 0, 0, 0, true);
        GL11.glPopMatrix();
    }

    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int id,
        RenderBlocks renderer) {
        draw(renderer, x, y, z, false);
        return true;
    }

    private void draw(RenderBlocks renderer, int x, int y, int z, boolean inventory) {
        BlockFluixManaPool pool = BotaniaApplie.pool;
        Tessellator t = Tessellator.instance;
        if (!inventory) t.setBrightness(pool.getMixedBrightnessForBlock(renderer.blockAccess, x, y, z));
        for (int[] bounds : PARTS) {
            renderer.setRenderBounds(
                bounds[0] / 16D,
                bounds[1] / 16D,
                bounds[2] / 16D,
                bounds[3] / 16D,
                bounds[4] / 16D,
                bounds[5] / 16D);
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (side == ForgeDirection.DOWN && bounds[1] > 0) continue;
                IIcon icon = side.ordinal() == bounds[6] ? (bounds[1] == 0 ? pool.inside : pool.trim)
                    : pool.getIcon(side.ordinal(), 0);
                if (inventory) {
                    t.startDrawingQuads();
                    t.setNormal(side.offsetX, side.offsetY, side.offsetZ);
                } else {
                    float light = side.offsetY == 1 ? 1 : side.offsetY == -1 ? .5F : side.offsetZ == 0 ? .6F : .8F;
                    t.setColorOpaque_F(light, light, light);
                }
                switch (side) {
                    case DOWN -> renderer.renderFaceYNeg(pool, x, y, z, icon);
                    case UP -> renderer.renderFaceYPos(pool, x, y, z, icon);
                    case NORTH -> renderer.renderFaceZNeg(pool, x, y, z, icon);
                    case SOUTH -> renderer.renderFaceZPos(pool, x, y, z, icon);
                    case WEST -> renderer.renderFaceXNeg(pool, x, y, z, icon);
                    case EAST -> renderer.renderFaceXPos(pool, x, y, z, icon);
                    default -> {}
                }
                if (inventory) t.draw();
            }
        }
        renderer.setRenderBounds(0, 0, 0, 1, 1, 1);
    }

    @Override
    public void renderTileEntityAt(TileEntity tile, double x, double y, double z, float partial) {
        TileFluixManaPool pool = (TileFluixManaPool) tile;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        bindTexture(TextureMap.locationBlocksTexture);
        GL11.glTranslated(x, y, z);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1, 1, 1, 1);
        Block below = tile.getWorldObj()
            .getBlock(tile.xCoord, tile.yCoord - 1, tile.zCoord);
        if (below instanceof IPoolOverlayProvider provider)
            surface(provider.getIcon(pool.getWorldObj(), pool.xCoord, pool.yCoord - 1, pool.zCoord), .063, 255);
        if (pool.displayed() > 0) surface(BlockPool.manaIcon, .065 + .4 * pool.fraction(), 190);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private void surface(IIcon icon, double h, int alpha) {
        if (icon == null) return;
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setBrightness(0xf000f0);
        t.setColorRGBA(255, 255, 255, alpha);
        t.addVertexWithUV(.0625, h, .0625, icon.getMinU(), icon.getMinV());
        t.addVertexWithUV(.0625, h, .9375, icon.getMinU(), icon.getMaxV());
        t.addVertexWithUV(.9375, h, .9375, icon.getMaxU(), icon.getMaxV());
        t.addVertexWithUV(.9375, h, .0625, icon.getMaxU(), icon.getMinV());
        t.draw();
    }
}
