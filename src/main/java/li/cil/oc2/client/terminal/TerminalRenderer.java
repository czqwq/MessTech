/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.terminal;

import java.util.Arrays;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.client.sound.SoundPlayer;
import li.cil.oc2.terminal.Terminal;

/** Batches the primary Terminus atlas and any needed Unicode pages on the caller's XY plane. */
@SideOnly(Side.CLIENT)
public final class TerminalRenderer {

    private static final ResourceLocation FONT = new ResourceLocation("oc2", "textures/font/terminus.png");
    private static final int W = Terminal.CHAR_WIDTH;
    private static final int H = Terminal.CHAR_HEIGHT;
    private static final double PIXEL = 1.0 / 256;
    // The bold DEL glyph is a solid tile in OC2's Terminus atlas.
    private static final double WHITE_U = (31 * W + W / 2) * PIXEL;
    private static final double WHITE_V = (7 * H + H / 2) * PIXEL;
    private static final int[] NORMAL = { 0x010101, 0xEE3322, 0x33CC44, 0xDDBB11, 0x1188EE, 0xDD33CC, 0x22BBCC,
        0xCCCCCC };
    private static final int[] BRIGHT = { 0x555555, 0xFF7766, 0x66FF77, 0xFFEE55, 0x55BBFF, 0xFF88FF, 0x66EEFF,
        0xFFFFFF };
    private static final int[] DIM = { 0x010101, 0x772211, 0x116622, 0x886611, 0x115588, 0x771177, 0x116677, 0x777777 };
    // Render-thread scratch space. One linked list per Minecraft font page, stored as cell index + 1.
    private static final ResourceLocation[] UNICODE_PAGES = new ResourceLocation[256];
    private static final int[] PAGE_HEAD = new int[256];
    private static final int[] NEXT = new int[Terminal.WIDTH * Terminal.HEIGHT];

    private TerminalRenderer() {}

    public static void draw(final Terminal terminal, final float x, final float y, final float width,
        final float height) {
        if (terminal == null || width <= 0 || height <= 0) {
            return;
        }
        if (terminal.consumePendingBell()) {
            SoundPlayer.bell();
        }
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_TRANSFORM_BIT);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(x, y, 0);
            GL11.glScalef(width / terminal.getWidth(), height / terminal.getHeight(), 1);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(FONT);
            final Tessellator tessellator = Tessellator.instance;
            synchronized (terminal) {
                Arrays.fill(PAGE_HEAD, 0);
                final boolean blink = (System.currentTimeMillis() + terminal.hashCode()) % 1000 >= 500;
                final boolean cursor = blink && terminal.isCursorVisible() && terminal.getScrollOffset() == 0;
                tessellator.startDrawingQuads();
                try {
                    build(terminal, tessellator, blink, cursor);
                } finally {
                    tessellator.draw();
                }
                drawUnicode(terminal, tessellator, cursor);
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void build(final Terminal terminal, final Tessellator batch, final boolean blink,
        final boolean cursor) {
        for (int row = 0; row < Terminal.HEIGHT; row++) {
            final int cursorX = cursor && terminal.getCursorY() == row ? terminal.getCursorX() : -1;
            final int top = row * H;
            // Adjacent cells usually share their background. Draw one rectangle for each run.
            int runStart = 0;
            int runColor = -1;
            for (int col = 0; col < Terminal.WIDTH; col++) {
                final int background = color(terminal.getDisplayCell(row, col), col == cursorX);
                if (background != runColor) {
                    if (col > runStart) {
                        fill(batch, runStart * W, top, col * W, top + H, runColor);
                    }
                    runStart = col;
                    runColor = background;
                }
            }
            fill(batch, runStart * W, top, Terminal.WIDTH * W, top + H, runColor);
            for (int col = 0; col < Terminal.WIDTH; col++) {
                final int cell = terminal.getDisplayCell(row, col);
                if (!Terminal.isVisible(cell) || (!blink && Terminal.isBlinking(cell))) {
                    continue;
                }
                final int left = col * W;
                final int foreground = color(cell, col != cursorX);
                int code = Terminal.getCharacter(cell);
                if (code > 0xFF) {
                    if (Minecraft.getMinecraft().fontRenderer.getCharWidth((char) code) > 0) {
                        final int index = row * Terminal.WIDTH + col;
                        final int page = code >>> 8;
                        NEXT[index] = PAGE_HEAD[page];
                        PAGE_HEAD[page] = index + 1;
                        code = 0;
                    } else {
                        code = '?';
                    }
                }
                if (code > 0 && code != ' ' && (code < 0x7F || code > 0xA0)) {
                    final int tileX = code % 16 + (Terminal.isBold(cell) ? 16 : 0);
                    final int tileY = code / 16;
                    final double u = tileX * W * PIXEL;
                    final double v = tileY * H * PIXEL;
                    quad(batch, left, top, left + W, top + H, foreground, u, v, u + W * PIXEL, v + H * PIXEL);
                }
                if (Terminal.isUnderline(cell)) {
                    fill(batch, left, top + H - 3, left + W, top + H - 2, foreground);
                }
            }
        }
    }

    private static void drawUnicode(final Terminal terminal, final Tessellator batch, final boolean cursor) {
        for (int page = 1; page < PAGE_HEAD.length; page++) {
            if (PAGE_HEAD[page] == 0) {
                continue;
            }
            if (UNICODE_PAGES[page] == null) {
                UNICODE_PAGES[page] = new ResourceLocation(
                    "minecraft",
                    String.format(Locale.ROOT, "textures/font/unicode_page_%02x.png", page));
            }
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(UNICODE_PAGES[page]);
            batch.startDrawingQuads();
            try {
                for (int i = PAGE_HEAD[page] - 1; i >= 0; i = NEXT[i] - 1) {
                    final int row = i / Terminal.WIDTH;
                    final int col = i % Terminal.WIDTH;
                    final int cell = terminal.getDisplayCell(row, col);
                    final int code = Terminal.getCharacter(cell);
                    final int cursorX = cursor && terminal.getCursorY() == row ? terminal.getCursorX() : -1;
                    final int foreground = color(cell, col != cursorX);
                    final int left = col * W;
                    final int top = row * H;
                    // OC1 GPU scripts pad wide characters with a space. Never overwrite the next printed character.
                    final boolean wide = isWide(code) && col + 1 < Terminal.WIDTH
                        && cursorX != col + 1
                        && Terminal.getCharacter(terminal.getDisplayCell(row, col + 1)) == ' ';
                    final double u = (code & 15) / 16.0;
                    final double v = (code >> 4 & 15) / 16.0;
                    quad(
                        batch,
                        left,
                        top,
                        left + (wide ? 2 * W : W),
                        top + H,
                        foreground,
                        u,
                        v,
                        u + 1.0 / 16,
                        v + 1.0 / 16);
                }
            } finally {
                batch.draw();
            }
        }
    }

    private static boolean isWide(final int code) {
        return (code >= 0x1100 && code <= 0x115F) || (code >= 0x2E80 && code <= 0xA4CF)
            || (code >= 0xAC00 && code <= 0xD7A3)
            || (code >= 0xF900 && code <= 0xFAFF)
            || (code >= 0xFE10 && code <= 0xFE6F)
            || (code >= 0xFF01 && code <= 0xFF60)
            || (code >= 0xFFE0 && code <= 0xFFE6);
    }

    private static int color(final int cell, final boolean foreground) {
        final int index = foreground ? Terminal.getForegroundColorIndex(cell) : Terminal.getBackgroundColorIndex(cell);
        final boolean bright = foreground ? Terminal.isForegroundBright(cell) : Terminal.isBackgroundBright(cell);
        return Terminal.isDim(cell) ? DIM[index] : bright ? BRIGHT[index] : NORMAL[index];
    }

    private static void fill(final Tessellator batch, final int x0, final int y0, final int x1, final int y1,
        final int color) {
        quad(batch, x0, y0, x1, y1, color, WHITE_U, WHITE_V, WHITE_U, WHITE_V);
    }

    private static void quad(final Tessellator batch, final int x0, final int y0, final int x1, final int y1,
        final int color, final double u0, final double v0, final double u1, final double v1) {
        batch.setColorOpaque_I(color);
        batch.addVertexWithUV(x0, y1, 0, u0, v1);
        batch.addVertexWithUV(x1, y1, 0, u1, v1);
        batch.addVertexWithUV(x1, y0, 0, u1, v0);
        batch.addVertexWithUV(x0, y0, 0, u0, v0);
    }
}
