package com.refinedmods.refinedstorage.legacy.render;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSMonitorNode;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** StorageMonitorBlockEntityRenderer, with a Forge item renderer or a tinted fluid sprite on its front face. */
@SideOnly(Side.CLIENT)
final class RSMonitorRenderer extends TileEntitySpecialRenderer {

    private final Map<RSMonitorNode, Display> displays = new WeakHashMap<>();
    private final DecimalFormat counts = new DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.US));
    private final RenderItem items = new RenderItem();

    @Override
    public void renderTileEntityAt(TileEntity tile, double x, double y, double z, float partialTick) {
        if (!(tile instanceof RSMonitorNode node) || !node.active || node.filters[0] == null) return;
        ForgeDirection facing = node.direction();
        if (covered(node, facing)) return;
        Display display = displays.computeIfAbsent(node, ignored -> new Display());
        display.update(node.filters[0], node.displayAmount, counts);
        float oldLightX = OpenGlHelper.lastBrightnessX;
        float oldLightY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_LIGHTING_BIT
                | GL11.GL_TEXTURE_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TRANSFORM_BIT);
        GL11.glPushMatrix();
        try {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glTranslated(x + .5, y + .5, z + .5);
            int angle = RSMesh.orientation(facing, node.roll);
            GL11.glRotatef(-90 * (angle & 3), 0, 1, 0);
            GL11.glRotatef(-90 * (angle >> 2), 1, 0, 0);
            GL11.glRotatef(180, 0, 1, 0);
            GL11.glTranslatef(0, 0, .51F);
            text(display.amount, -.23F);
            if (display.item != null) {
                drawItem(display.item);
            } else if (display.fluid != null) {
                drawFluid(display.fluid);
            }
        } finally {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldLightX, oldLightY);
        }
    }

    // Match the static mesh's face culling before invoking another mod's potentially expensive item renderer.
    private static boolean covered(RSMonitorNode node, ForgeDirection facing) {
        World world = node.getWorldObj();
        int x = node.xCoord + facing.offsetX;
        int y = node.yCoord + facing.offsetY;
        int z = node.zCoord + facing.offsetZ;
        return world != null && world.blockExists(x, y, z)
            && world.getBlock(x, y, z)
                .isOpaqueCube();
    }

    private void text(String label, float y) {
        FontRenderer font = func_147498_b();
        int width = font.getStringWidth(label);
        if (width <= 0) return;
        float scale = Math.min(1F / 124, .70F / width);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(-.5F * width * scale, y, .01F);
            GL11.glScalef(scale, -scale, scale);
            font.drawString(label, 0, 0, 0xFFFFFF);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private void drawItem(ItemStack stack) {
        GL11.glEnable(GL11.GL_NORMALIZE);
        GL11.glScalef(.3F / 16F, -.3F / 16F, .0005F);
        RenderHelper.enableGUIStandardItemLighting();
        // The vanilla GUI helper adds 50 to zLevel. Center even a 3D block icon just above the panel.
        items.zLevel = -50;
        items.renderItemAndEffectIntoGUI(
            func_147498_b(),
            Minecraft.getMinecraft()
                .getTextureManager(),
            stack,
            -8,
            -8);
    }

    private void drawFluid(FluidStack stack) {
        Fluid fluid = stack.getFluid();
        IIcon icon = fluid.getIcon(stack);
        if (icon == null) {
            Block block = fluid.getBlock();
            if (block != null) icon = block.getIcon(1, 0);
        }
        if (icon == null) {
            text(stack.getLocalizedName(), .04F);
            return;
        }
        bindTexture(TextureMap.locationBlocksTexture);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setBrightness(0xF000F0);
        t.setColorOpaque_I(fluid.getColor(stack));
        t.addVertexWithUV(-.15, .15, 0, icon.getMinU(), icon.getMinV());
        t.addVertexWithUV(-.15, -.15, 0, icon.getMinU(), icon.getMaxV());
        t.addVertexWithUV(.15, -.15, 0, icon.getMaxU(), icon.getMaxV());
        t.addVertexWithUV(.15, .15, 0, icon.getMaxU(), icon.getMinV());
        t.draw();
    }

    /** Avoid copying large item NBT and formatting an unchanged amount every frame. Does not retain a world. */
    private static final class Display {

        private RSKey key;
        private ItemStack item;
        private FluidStack fluid;
        private long previous;
        private String amount;

        void update(RSKey resource, long count, DecimalFormat format) {
            if (!resource.equals(key)) {
                key = resource;
                item = resource.item(1);
                fluid = resource.fluid(1000);
                amount = null;
            }
            if (amount == null || previous != count) {
                amount = resource.isFluid() ? format.format(BigDecimal.valueOf(count, 3)) + "B" : format.format(count);
                previous = count;
            }
        }
    }
}
