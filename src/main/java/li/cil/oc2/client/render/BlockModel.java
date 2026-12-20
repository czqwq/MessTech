/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.gson.Gson;

/**
 * OC2's voxel models consist of axis-aligned quads with atlas UVs, including flipped strips. Each row in
 * models/blocks is [side, cull, from xyz, to xyz, u0, v0, u1, v1]. The 1.7 atlas requires square sprites,
 * so the source patches are packed with duplicated edge pixels. UVs stay in icon units until stitching.
 */
final class BlockModel {

    private static final Gson GSON = new Gson();
    private static final float[] SHADE = { 0.5f, 1f, 0.8f, 0.8f, 0.6f, 0.6f };
    // Top left, bottom left, bottom right, top right. Bits 0,1,2 select maximum X,Y,Z respectively.
    static final int[][] CORNERS = { { 4, 0, 1, 5 }, { 2, 6, 7, 3 }, { 3, 1, 0, 2 }, { 6, 4, 5, 7 }, { 2, 0, 4, 6 },
        { 7, 5, 1, 3 } };
    private final Quad[][] angles = new Quad[6][];
    private final boolean fullBright;
    final IIcon icon;

    BlockModel(String name, IIcon icon) {
        this.icon = icon;
        fullBright = name.equals("network_connector_indicator") || name.equals("transposer_glow");
        float[][] rows = load(name);
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            Rotation rotation = new Rotation(name, facing);
            Quad[] quads = new Quad[rows.length];
            for (int i = 0; i < rows.length; i++) {
                quads[i] = new Quad(rows[i], rotation);
            }
            angles[facing.ordinal()] = quads;
        }
    }

    private static float[][] load(String name) {
        String path = "/assets/oc2/models/blocks/" + name + ".json";
        try (InputStream stream = BlockModel.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing model " + path);
            return GSON.fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), float[][].class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load OC2 block model " + name, e);
        }
    }

    void inventory(ForgeDirection facing) {
        Tessellator t = Tessellator.instance;
        for (Quad quad : angles[facing.ordinal()]) {
            ForgeDirection n = quad.normal;
            t.setNormal(n.offsetX, n.offsetY, n.offsetZ);
            quad.emit(t, icon, 0, 0, 0, false);
        }
    }

    void render(Draw draw, ForgeDirection facing, int color) {
        Tessellator t = Tessellator.instance;
        float red = (color >> 16 & 255) / 255f;
        float green = (color >> 8 & 255) / 255f;
        float blue = (color & 255) / 255f;
        ForgeDirection last = null;
        for (Quad quad : angles[facing.ordinal()]) {
            ForgeDirection n = quad.normal;
            if (quad.cull && draw.covered(n)) continue;
            if (n != last) {
                last = n;
                draw.light(t, n, red, green, blue, fullBright);
            }
            quad.emit(t, draw.override == null ? icon : draw.override, draw.x, draw.y, draw.z, draw.override != null);
        }
    }

    /** Reuse one light/visibility lookup per face even on a cable with six independent attachments. */
    static final class Draw {

        private final IBlockAccess world;
        private final int x, y, z;
        private final IIcon override;
        private final boolean renderAll;
        private final int[] brightness = new int[6];
        private int checked, hidden;
        private final int centerLight;

        Draw(IBlockAccess world, int x, int y, int z, RenderBlocks renderer) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            override = renderer.overrideBlockTexture;
            renderAll = renderer.renderAllFaces;
            centerLight = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        }

        private boolean covered(ForgeDirection n) {
            int mask = 1 << n.ordinal();
            if ((checked & mask) == 0) {
                checked |= mask;
                int a = x + n.offsetX;
                int b = y + n.offsetY;
                int c = z + n.offsetZ;
                if (b < 0 || b >= 256 || world instanceof World level && !level.blockExists(a, b, c)) {
                    brightness[n.ordinal()] = centerLight;
                    return false;
                }
                if (!renderAll && world.getBlock(a, b, c)
                    .isOpaqueCube()) hidden |= mask;
                int adjacent = world.getLightBrightnessForSkyBlocks(a, b, c, 0);
                brightness[n.ordinal()] = Math.max(centerLight & 0xFF, adjacent & 0xFF)
                    | Math.max(centerLight & 0xFF0000, adjacent & 0xFF0000);
            }
            return (hidden & mask) != 0;
        }

        private void light(Tessellator t, ForgeDirection n, float red, float green, float blue, boolean glow) {
            if ((checked & (1 << n.ordinal())) == 0) covered(n);
            float shade = glow ? 1f : SHADE[n.ordinal()];
            t.setColorOpaque_F(red * shade, green * shade, blue * shade);
            t.setBrightness(glow ? 0xF000F0 : brightness[n.ordinal()]);
        }

        void facade(Block block, int meta) {
            Tessellator t = Tessellator.instance;
            int color = block.getRenderColor(meta);
            for (ForgeDirection n : ForgeDirection.VALID_DIRECTIONS) {
                if (covered(n)) continue;
                IIcon surface = override == null ? block.getIcon(n.ordinal(), meta) : override;
                if (surface == null) continue;
                light(t, n, (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, false);
                Quad.unitFace(t, surface, n.ordinal(), x, y, z);
            }
        }
    }

    private static final class Quad {

        private final ForgeDirection normal;
        private final boolean cull;
        private final float[] vertices = new float[12];
        private final float u0, v0, u1, v1;

        Quad(float[] row, Rotation rotation) {
            int side = (int) row[0];
            normal = rotation.rotate(ForgeDirection.getOrientation(side));
            cull = row[1] != 0;
            for (int i = 0; i < 4; i++) {
                int corner = CORNERS[side][i];
                float x = row[2 + ((corner & 1) != 0 ? 3 : 0)] / 16f - 0.5f;
                float y = row[3 + ((corner & 2) != 0 ? 3 : 0)] / 16f - 0.5f;
                float z = row[4 + ((corner & 4) != 0 ? 3 : 0)] / 16f - 0.5f;
                rotation.write(vertices, i * 3, x, y, z);
            }
            u0 = row[8];
            v0 = row[9];
            u1 = row[10];
            v1 = row[11];
        }

        void emit(Tessellator t, IIcon sprite, int x, int y, int z, boolean breaking) {
            float left = sprite.getInterpolatedU(u0);
            float right = sprite.getInterpolatedU(u1);
            float top = sprite.getInterpolatedV(v0);
            float bottom = sprite.getInterpolatedV(v1);
            for (int i = 0; i < 4; i++) {
                float a = vertices[i * 3];
                float b = vertices[i * 3 + 1];
                float c = vertices[i * 3 + 2];
                float u = i < 2 ? left : right;
                float v = i == 0 || i == 3 ? top : bottom;
                if (breaking) {
                    // Draw one continuous crack texture across coplanar pieces.
                    u = sprite.getInterpolatedU(16 * switch (normal) {
                        case NORTH -> 1 - a;
                        case EAST -> 1 - c;
                        case WEST -> c;
                        default -> a;
                    });
                    v = sprite.getInterpolatedV(16 * switch (normal) {
                        case UP -> c;
                        case DOWN -> 1 - c;
                        default -> 1 - b;
                    });
                }
                t.addVertexWithUV(x + (double) a, y + (double) b, z + (double) c, u, v);
            }
        }

        static void unitFace(Tessellator t, IIcon icon, int side, int x, int y, int z) {
            for (int i = 0; i < 4; i++) {
                int mask = CORNERS[side][i];
                t.addVertexWithUV(
                    x + (mask & 1),
                    y + (mask >> 1 & 1),
                    z + (mask >> 2 & 1),
                    i < 2 ? icon.getMinU() : icon.getMaxU(),
                    i == 0 || i == 3 ? icon.getMinV() : icon.getMaxV());
            }
        }
    }

    /** Clockwise quarter turns in the order used by OC2's block states. */
    private static final class Rotation {

        private final int yaw, pitch;

        Rotation(String name, ForgeDirection facing) {
            int horizontal = switch (facing) {
                case EAST -> 1;
                case SOUTH -> 2;
                case WEST -> 3;
                default -> 0;
            };
            if (name.startsWith("network_connector")) {
                // In the connector model the contact is at the bottom, facing out of the top.
                pitch = facing == ForgeDirection.UP ? 0 : facing == ForgeDirection.DOWN ? 2 : 1;
                yaw = facing == ForgeDirection.DOWN ? 2 : horizontal;
            } else if (name.startsWith("cable_")) {
                // The links extend from the center towards positive Z.
                pitch = facing.offsetY & 3;
                yaw = facing.offsetY != 0 ? 3 : (horizontal + 2) & 3;
            } else {
                pitch = -facing.offsetY & 3;
                yaw = horizontal;
            }
        }

        ForgeDirection rotate(ForgeDirection direction) {
            float[] vector = new float[3];
            write(vector, 0, direction.offsetX, direction.offsetY, direction.offsetZ);
            for (ForgeDirection n : ForgeDirection.VALID_DIRECTIONS) {
                if (vector[0] == n.offsetX + 0.5f && vector[1] == n.offsetY + 0.5f && vector[2] == n.offsetZ + 0.5f) {
                    return n;
                }
            }
            throw new IllegalArgumentException("Invalid face " + direction);
        }

        void write(float[] dest, int index, float x, float y, float z) {
            for (int i = 0; i < pitch; i++) {
                float tmp = z;
                z = -y;
                y = tmp;
            }
            for (int i = 0; i < yaw; i++) {
                float tmp = x;
                x = -z;
                z = tmp;
            }
            dest[index] = x + 0.5f;
            dest[index + 1] = y + 0.5f;
            dest[index + 2] = z + 0.5f;
        }
    }
}
