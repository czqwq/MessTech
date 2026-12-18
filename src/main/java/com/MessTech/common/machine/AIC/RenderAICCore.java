package com.MessTech.common.machine.AIC;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import tectech.thing.casing.TTCasingsContainer;

/**
 * 集成工业系统的协议核心 TESR。
 * <p>
 * 等离子核心球仍然用程序噪声贴图（3 层球壳 + 加色光冕）；三道旋转绕组环改成神锻式：
 * 从静态环结构数据 {@link AICRingStructure#RING} 逐格取方块 + 真实方块贴图（神锻 T1/T2/T3 机壳、金块、萤石），
 * 烘焙成显示列表后整体旋转。因此成型后的动态环和成型前的实体环外观一致，只是转起来了。
 */
@SideOnly(Side.CLIENT)
public class RenderAICCore extends TileEntitySpecialRenderer {

    private static final float CORE_RADIUS = 11.5F;
    private static final float[] RING_SPEED = { 1.6F, -1.1F, 2.1F };
    /** 环相对核心的轴向位置（模型坐标 X：100/113/126，核心在 113）。 */
    private static final float[] RING_AXIAL = { -13.0F, 0.0F, 13.0F };
    private static final FloatBuffer[] RING_TRANSFORMS = new FloatBuffer[ExtendedFacing.VALUES.length];
    private static final float[] FACE_SHADE = { 0.55F, 1.00F, 0.80F, 0.82F, 0.62F, 0.66F };

    private static int plasmaTexture = -1;
    private static int glowTexture = -1;
    private static int sphereList = -1;
    private static int[] ringLists;

    /** 资源包重载后方块贴图图集变了，环模型的 UV 必须重新烘焙。 */
    public static void registerReloadListener() {
        final IResourceManagerReloadListener listener = new IResourceManagerReloadListener() {

            @Override
            public void onResourceManagerReload(IResourceManager resourceManager) {
                invalidateRingLists();
            }
        };
        ((IReloadableResourceManager) Minecraft.getMinecraft()
            .getResourceManager()).registerReloadListener(listener);
    }

    private static void invalidateRingLists() {
        if (ringLists != null) {
            for (int list : ringLists) {
                if (list != -1) GL11.glDeleteLists(list, 1);
            }
            ringLists = null;
        }
    }

    @Override
    public void renderTileEntityAt(TileEntity tile, double x, double y, double z, float partialTicks) {
        if (!(tile instanceof TileEntityAICCore core)) return;
        if (!core.isRendererActive()) return;
        init();
        final float time = (core.getWorldObj() == null ? 0L
            : core.getWorldObj()
                .getTotalWorldTime())
            + partialTicks;

        GL11.glPushMatrix();
        GL11.glTranslated(x + 0.5D, y + 0.5D, z + 0.5D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glColor4f(1F, 1F, 1F, 1F);

        drawCore(time);
        drawCorona();
        drawRings(core.getRingAnimationTime(partialTicks), core.getRingTier(), core.getFacing());

        GL11.glColor4f(1F, 1F, 1F, 1F);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glPopMatrix();
    }

    // ---------------------------------------------------------------- core sphere

    private static void drawCore(float time) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, plasmaTexture);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(true);

        GL11.glPushMatrix();
        GL11.glRotatef(time * 0.35F, 0.25F, 1F, 0.10F);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        GL11.glCallList(sphereList);
        GL11.glPopMatrix();

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glDepthMask(false);
        final float[][] axes = { { 1F, 0.40F, 0.30F }, { 0.50F, 0.20F, 1F } };
        final float[] speeds = { 0.55F, -0.70F };
        final float[] alphas = { 0.34F, 0.20F };
        for (int i = 0; i < 2; i++) {
            GL11.glPushMatrix();
            GL11.glRotatef(time * speeds[i], axes[i][0], axes[i][1], axes[i][2]);
            final float scale = 1F + 0.02F * (i + 1);
            GL11.glScalef(scale, scale, scale);
            GL11.glColor4f(1F, 0.82F - 0.12F * i, 0.55F - 0.15F * i, alphas[i]);
            GL11.glCallList(sphereList);
            GL11.glPopMatrix();
        }
        GL11.glDepthMask(true);
    }

    private static void drawCorona() {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glowTexture);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glDepthMask(false);
        GL11.glPushMatrix();
        GL11.glRotatef(-RenderManager.instance.playerViewY, 0F, 1F, 0F);
        GL11.glRotatef(RenderManager.instance.playerViewX, 1F, 0F, 0F);
        final float s = CORE_RADIUS * 2.7F;
        GL11.glColor4f(1F, 0.56F, 0.20F, 0.55F);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0F, 0F);
        GL11.glVertex3f(-s, -s, 0F);
        GL11.glTexCoord2f(1F, 0F);
        GL11.glVertex3f(s, -s, 0F);
        GL11.glTexCoord2f(1F, 1F);
        GL11.glVertex3f(s, s, 0F);
        GL11.glTexCoord2f(0F, 1F);
        GL11.glVertex3f(-s, s, 0F);
        GL11.glEnd();
        GL11.glPopMatrix();
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
    }

    // ---------------------------------------------------------------- rotating block rings

    private static void drawRings(float time, int tier, ExtendedFacing facing) {
        final int count = Math.max(0, Math.min(3, tier));
        if (count == 0) return;
        if (ringLists == null) return;
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(TextureMap.locationBlocksTexture);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDepthMask(true);
        GL11.glColor4f(1F, 1F, 1F, 1F);
        FloatBuffer orientation = RING_TRANSFORMS[facing.getIndex()];
        if (orientation == null) {
            orientation = BufferUtils.createFloatBuffer(16);
            AICRingStructure.writeTransform(facing, orientation);
            RING_TRANSFORMS[facing.getIndex()] = orientation;
        }
        GL11.glPushMatrix();
        GL11.glMultMatrix(orientation);
        for (int i = 0; i < count; i++) {
            GL11.glPushMatrix();
            GL11.glTranslatef(RING_AXIAL[i], 0F, 0F);
            GL11.glRotatef(time * RING_SPEED[i], 1F, 0F, 0F);
            GL11.glCallList(ringLists[i]);
            GL11.glPopMatrix();
        }
        GL11.glPopMatrix();
        GL11.glColor4f(1F, 1F, 1F, 1F);
    }

    // ---------------------------------------------------------------- lazy GL assets

    private static void init() {
        if (plasmaTexture == -1) {
            plasmaTexture = buildPlasmaTexture();
            glowTexture = buildGlowTexture();
        }
        if (sphereList == -1) {
            sphereList = buildSphere(CORE_RADIUS, 48, 32);
        }
        if (ringLists == null) {
            ringLists = new int[AICRingStructure.RING_COUNT];
            for (int tier = 0; tier < AICRingStructure.RING_COUNT; tier++) {
                ringLists[tier] = buildRingModel(tier);
            }
        }
    }

    private static int buildSphere(float radius, int segments, int rings) {
        final int list = GL11.glGenLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < rings; i++) {
            final double theta0 = Math.PI * i / rings;
            final double theta1 = Math.PI * (i + 1) / rings;
            for (int j = 0; j < segments; j++) {
                final double phi0 = 2 * Math.PI * j / segments;
                final double phi1 = 2 * Math.PI * (j + 1) / segments;
                vertex(radius, theta0, phi0, j, i, segments, rings);
                vertex(radius, theta1, phi0, j, i + 1, segments, rings);
                vertex(radius, theta1, phi1, j + 1, i + 1, segments, rings);
                vertex(radius, theta0, phi1, j + 1, i, segments, rings);
            }
        }
        GL11.glEnd();
        GL11.glEndList();
        return list;
    }

    private static void vertex(float radius, double theta, double phi, int u, int v, int segments, int rings) {
        final float x = (float) (Math.sin(theta) * Math.cos(phi) * radius);
        final float y = (float) (Math.cos(theta) * radius);
        final float z = (float) (Math.sin(theta) * Math.sin(phi) * radius);
        GL11.glTexCoord2f(u / (float) segments, v / (float) rings);
        GL11.glVertex3f(x, y, z);
    }

    /** 用静态环结构数据逐格烘焙显示列表：每个方块面用方块自己的图标（真实贴图）。 */
    private static int buildRingModel(int tier) {
        final String[][] shape = AICRingStructure.RING[tier];
        final int layers = shape.length;
        final int rows = shape[0].length;
        final int half = (layers - 1) / 2;
        final Set<Long> occupied = new HashSet<>();
        for (int yIndex = 0; yIndex < layers; yIndex++) {
            for (int zRow = 0; zRow < rows; zRow++) {
                final String row = shape[yIndex][zRow];
                for (int i = 0; i < row.length(); i++) {
                    if (row.charAt(i) == ' ') continue;
                    final int dx = i - row.length() / 2;
                    final int dy = half - yIndex;
                    final int dz = zRow - half;
                    occupied.add(pack(dx, dy, dz));
                }
            }
        }

        final int list = GL11.glGenLists(1);
        GL11.glNewList(list, GL11.GL_COMPILE);
        GL11.glBegin(GL11.GL_QUADS);
        for (int yIndex = 0; yIndex < layers; yIndex++) {
            for (int zRow = 0; zRow < rows; zRow++) {
                final String row = shape[yIndex][zRow];
                for (int i = 0; i < row.length(); i++) {
                    final char c = row.charAt(i);
                    if (c == ' ') continue;
                    final Block block = blockFor(c);
                    if (block == null) continue;
                    final int meta = metaFor(c);
                    final int dx = i - row.length() / 2;
                    final int dy = half - yIndex;
                    final int dz = zRow - half;
                    for (int face = 0; face < 6; face++) {
                        if (occupied.contains(pack(dx + FACE_DX[face], dy + FACE_DY[face], dz + FACE_DZ[face])))
                            continue;
                        final IIcon icon = block.getIcon(face, meta);
                        if (icon == null) continue;
                        emitFace(dx, dy, dz, face, icon, brightness(block, face));
                    }
                }
            }
        }
        GL11.glEnd();
        GL11.glEndList();
        return list;
    }

    private static final int[] FACE_DX = { 0, 0, 0, 0, -1, 1 };
    private static final int[] FACE_DY = { -1, 1, 0, 0, 0, 0 };
    private static final int[] FACE_DZ = { 0, 0, -1, 1, 0, 0 };

    private static long pack(int dx, int dy, int dz) {
        return ((long) (dx + 8) << 16) | ((long) (dy + 64) << 8) | (long) (dz + 64);
    }

    private static float brightness(Block block, int face) {
        if (block == Blocks.glowstone) return 1.0F;
        if (block == Blocks.gold_block) return Math.min(1.0F, FACE_SHADE[face] + 0.18F);
        return FACE_SHADE[face];
    }

    private static Block blockFor(char c) {
        switch (c) {
            case 'X':
            case 'Y':
            case 'Z':
                return TTCasingsContainer.GodforgeCasings;
            case 'D':
                return Blocks.gold_block;
            case 'E':
                return Blocks.glowstone;
            default:
                return null;
        }
    }

    private static int metaFor(char c) {
        switch (c) {
            case 'X':
                return 5;
            case 'Y':
                return 6;
            case 'Z':
                return 7;
            default:
                return 0;
        }
    }

    private static void emitFace(float dx, float dy, float dz, int face, IIcon icon, float shade) {
        final float x0 = dx - 0.5F, x1 = dx + 0.5F;
        final float y0 = dy - 0.5F, y1 = dy + 0.5F;
        final float z0 = dz - 0.5F, z1 = dz + 0.5F;
        final float u0 = icon.getMinU(), u1 = icon.getMaxU();
        final float v0 = icon.getMinV(), v1 = icon.getMaxV();
        GL11.glColor3f(shade, shade, shade);
        switch (face) {
            case 0:
                quad(x0, y0, z0, u0, v0, x1, y0, z0, u1, v0, x1, y0, z1, u1, v1, x0, y0, z1, u0, v1);
                break;
            case 1:
                quad(x0, y1, z1, u0, v1, x1, y1, z1, u1, v1, x1, y1, z0, u1, v0, x0, y1, z0, u0, v0);
                break;
            case 2:
                quad(x0, y0, z0, u0, v1, x0, y1, z0, u0, v0, x1, y1, z0, u1, v0, x1, y0, z0, u1, v1);
                break;
            case 3:
                quad(x1, y0, z1, u1, v1, x1, y1, z1, u1, v0, x0, y1, z1, u0, v0, x0, y0, z1, u0, v1);
                break;
            case 4:
                quad(x0, y0, z1, u1, v1, x0, y1, z1, u1, v0, x0, y1, z0, u0, v0, x0, y0, z0, u0, v1);
                break;
            default:
                quad(x1, y0, z0, u0, v1, x1, y1, z0, u0, v0, x1, y1, z1, u1, v0, x1, y0, z1, u1, v1);
                break;
        }
    }

    private static void quad(float xa, float ya, float za, float ua, float va, float xb, float yb, float zb, float ub,
        float vb, float xc, float yc, float zc, float uc, float vc, float xd, float yd, float zd, float ud, float vd) {
        GL11.glTexCoord2f(ua, va);
        GL11.glVertex3f(xa, ya, za);
        GL11.glTexCoord2f(ub, vb);
        GL11.glVertex3f(xb, yb, zb);
        GL11.glTexCoord2f(uc, vc);
        GL11.glVertex3f(xc, yc, zc);
        GL11.glTexCoord2f(ud, vd);
        GL11.glVertex3f(xd, yd, zd);
    }

    // ---------------------------------------------------------------- procedural star textures

    private static int buildPlasmaTexture() {
        final int size = 128;
        final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final float u = x / (float) size;
                final float v = y / (float) size;
                final float n = fbm(u * 6.0F, v * 6.0F) * 0.70F + fbm(u * 13.0F + 5.0F, v * 13.0F + 2.0F) * 0.40F;
                final float t = clamp(n);
                final float r, g, b;
                if (t < 0.35F) {
                    final float k = t / 0.35F;
                    r = 0.45F + 0.55F * k;
                    g = 0.06F + 0.30F * k;
                    b = 0.02F + 0.04F * k;
                } else if (t < 0.70F) {
                    final float k = (t - 0.35F) / 0.35F;
                    r = 1.0F;
                    g = 0.36F + 0.44F * k;
                    b = 0.06F + 0.22F * k;
                } else {
                    final float k = (t - 0.70F) / 0.30F;
                    r = 1.0F;
                    g = 0.80F + 0.17F * k;
                    b = 0.28F + 0.62F * k;
                }
                final int rgb = 0xFF000000 | ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
                image.setRGB(x, y, rgb);
            }
        }
        return upload(image);
    }

    private static int buildGlowTexture() {
        final int size = 128;
        final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final float dx = (x + 0.5F) / size * 2F - 1F;
                final float dy = (y + 0.5F) / size * 2F - 1F;
                final float d = (float) Math.sqrt(dx * dx + dy * dy);
                final float a = clamp(1F - d);
                final float alpha = a * a * a;
                final int rgb = ((int) (255 * alpha) << 24) | 0x00FFFFFF;
                image.setRGB(x, y, rgb);
            }
        }
        return upload(image);
    }

    private static int upload(BufferedImage image) {
        final int w = image.getWidth(), h = image.getHeight();
        final ByteBuffer buffer = BufferUtils.createByteBuffer(w * h * 4);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                final int p = image.getRGB(x, y);
                buffer.put((byte) ((p >> 16) & 0xFF));
                buffer.put((byte) ((p >> 8) & 0xFF));
                buffer.put((byte) (p & 0xFF));
                buffer.put((byte) ((p >> 24) & 0xFF));
            }
        }
        buffer.flip();
        final int texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
        return texture;
    }

    private static float fbm(float x, float y) {
        float sum = 0F, amplitude = 0.5F;
        for (int i = 0; i < 5; i++) {
            sum += amplitude * noise(x, y);
            x *= 2.03F;
            y *= 2.03F;
            amplitude *= 0.5F;
        }
        return sum;
    }

    private static float noise(float x, float y) {
        final int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        final float xf = x - xi, yf = y - yi;
        final float u = xf * xf * (3F - 2F * xf);
        final float v = yf * yf * (3F - 2F * yf);
        final float a = hash(xi, yi);
        final float b = hash(xi + 1, yi);
        final float c = hash(xi, yi + 1);
        final float d = hash(xi + 1, yi + 1);
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
    }

    private static float hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >> 13)) * 1274126177;
        h = h ^ (h >> 16);
        return (h & 0x7FFFFFFF) / (float) 0x7FFFFFFF;
    }

    private static float clamp(float v) {
        return v < 0F ? 0F : (v > 1F ? 1F : v);
    }
}
