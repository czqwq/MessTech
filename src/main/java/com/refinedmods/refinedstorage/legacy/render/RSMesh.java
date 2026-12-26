package com.refinedmods.refinedstorage.legacy.render;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.google.gson.Gson;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * Geometry from the Refined Mods block models. The legacy JSON retains the elements, UVs and texture slots.
 * The old atlas has no model loader, so bake the rotations once and resolve sprite UVs only after stitching.
 */
@SideOnly(Side.CLIENT)
final class RSMesh {

    private static final Gson GSON = new Gson();
    private static final float[] SHADE = { .5F, 1, .8F, .8F, .6F, .6F };
    // Bits select the high X/Y/Z coordinate. Vertices run top-left, bottom-left, bottom-right, top-right.
    private static final int[][] CORNERS = { { 4, 0, 1, 5 }, { 2, 6, 7, 3 }, { 3, 1, 0, 2 }, { 6, 4, 5, 7 },
        { 2, 0, 4, 6 }, { 7, 5, 1, 3 } };
    static final RSMesh CUBE = new RSMesh();
    private final Quad[][] quads = new Quad[16][];

    private RSMesh() {
        for (int angle = 0; angle < quads.length; ++angle) {
            quads[angle] = new Quad[6];
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                quads[angle][side.ordinal()] = new Quad(angle, side, side.ordinal(), new Element(), new Face(), false);
            }
        }
    }

    RSMesh(String name, String... slots) {
        this(name, false, slots);
    }

    RSMesh(String name, boolean portableDisk, String... slots) {
        String path = "/assets/refinedstorage/models/legacy/" + name + ".json";
        try (InputStream stream = RSMesh.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing " + path);
            Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            Element[] elements = GSON.fromJson(reader, Model.class).elements;
            List<String> textures = Arrays.asList(slots);
            for (int angle = 0; angle < quads.length; ++angle) {
                List<Quad> baked = new ArrayList<>();
                for (Element element : elements) {
                    for (Map.Entry<String, Face> entry : element.faces.entrySet()) {
                        Face face = entry.getValue();
                        int texture = textures.indexOf(face.texture.substring(1));
                        if (texture < 0) throw new IllegalArgumentException(path + " has unknown slot " + face.texture);
                        ForgeDirection side = ForgeDirection.valueOf(
                            entry.getKey()
                                .toUpperCase(Locale.ROOT));
                        baked.add(new Quad(angle, side, texture, element, face, portableDisk));
                    }
                }
                quads[angle] = baked.toArray(new Quad[0]);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read Refined Storage model " + path, e);
        }
    }

    // Two clockwise quarter-turns, pitch then yaw, matching ModelProviders' XRot and YRot.
    static int orientation(ForgeDirection facing, int roll) {
        return switch (facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            case UP -> 12 | (roll & 3);
            case DOWN -> 4 | (roll & 3);
            default -> 0;
        };
    }

    static int mounted(ForgeDirection support) {
        return switch (support) {
            case DOWN -> 0;
            case UP -> 8;
            default -> 4 | orientation(support.getOpposite(), 0);
        };
    }

    static int autocrafter(ForgeDirection output) {
        return mounted(output.getOpposite());
    }

    static int localFace(int angle, int side) {
        for (Quad quad : CUBE.quads[angle]) {
            if (quad.normal.ordinal() == side) return quad.slot;
        }
        return ForgeDirection.NORTH.ordinal();
    }

    static ForgeDirection diskSide(int angle, boolean portable) {
        // The portable disk projects out of local west, the racks out of local north.
        return CUBE.quads[angle][(portable ? ForgeDirection.WEST : ForgeDirection.NORTH).ordinal()].normal;
    }

    private static void rotate(float[] out, int start, int angle, float x, float y, float z) {
        for (int i = 0; i < (angle >> 2); ++i) {
            float previousY = y;
            y = z;
            z = -previousY;
        }
        for (int i = 0; i < (angle & 3); ++i) {
            float previousX = x;
            x = -z;
            z = previousX;
        }
        out[start] = x;
        out[start + 1] = y;
        out[start + 2] = z;
    }

    void draw(Draw draw, int angle, RSMaterials.Face[] materials, int state) {
        draw(draw, angle, materials, state, 0, 0, 0);
    }

    void draw(Draw draw, int angle, RSMaterials.Face[] materials, int state, int dx, int dy, int ledIndex) {
        if (dx != 0 || dy != 0) rotate(draw.offset, 0, angle, dx / 16F, dy / 16F, 0);
        else Arrays.fill(draw.offset, 0);
        for (Quad quad : quads[angle]) {
            if (this == CUBE && draw.hidden(quad.normal)) continue;
            if (draw.override != null) {
                quad.emit(draw, draw.override, false, 0);
                continue;
            }
            RSMaterials.Face face = materials[quad.slot];
            if (face.base[state] != null) quad.emit(draw, face.base[state], false, ledIndex);
            if (face.glow[state] != null) quad.emit(draw, face.glow[state], true, ledIndex);
        }
    }

    /** One per block. Chunk builders can call this on different threads with their own block accesses. */
    static final class Draw {

        final IBlockAccess world;
        final int x, y, z;
        private final IIcon override;
        private final boolean allFaces;
        private final int center;
        private final int[] brightness = new int[6];
        private final float[] offset = new float[3];
        private int checked, hidden;

        Draw(IBlockAccess world, int x, int y, int z, RenderBlocks renderer) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            override = renderer != null ? renderer.overrideBlockTexture : null;
            allFaces = renderer == null || renderer.renderAllFaces;
            center = world == null ? 0 : world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        }

        boolean available(int x, int y, int z) {
            return world instanceof World level ? level.blockExists(x, y, z) : y >= 0 && y < world.getHeight();
        }

        boolean hidden(ForgeDirection side) {
            if (world == null) return false;
            if ((checked & side.flag) == 0) {
                checked |= side.flag;
                int a = x + side.offsetX;
                int b = y + side.offsetY;
                int c = z + side.offsetZ;
                if (!available(a, b, c)) {
                    brightness[side.ordinal()] = center;
                } else {
                    if (!allFaces && world.getBlock(a, b, c)
                        .isOpaqueCube()) hidden |= side.flag;
                    int adjacent = world.getLightBrightnessForSkyBlocks(a, b, c, 0);
                    brightness[side.ordinal()] = Math.max(center & 0xFF, adjacent & 0xFF)
                        | Math.max(center & 0xFF0000, adjacent & 0xFF0000);
                }
            }
            return (hidden & side.flag) != 0;
        }

        private void light(Tessellator t, ForgeDirection normal, boolean shade, boolean glow) {
            if (world == null) {
                t.setNormal(normal.offsetX, normal.offsetY, normal.offsetZ);
                return;
            }
            if ((checked & normal.flag) == 0) hidden(normal);
            float light = shade && !glow ? SHADE[normal.ordinal()] : 1;
            t.setBrightness(glow ? 0xF000F0 : brightness[normal.ordinal()]);
            t.setColorOpaque_F(light, light, light);
        }
    }

    private static final class Quad {

        private final int slot;
        private final ForgeDirection normal;
        private final boolean shade;
        private final float[] xyz = new float[12];
        private final float u0, v0, u1, v1;

        Quad(int angle, ForgeDirection side, int slot, Element element, Face face, boolean portableDisk) {
            this.slot = slot;
            this.shade = element.shade;
            // A portable grid puts the disk in the west side, rotated 90 degrees around the model center.
            ForgeDirection local = portableDisk ? side.getRotation(ForgeDirection.DOWN) : side;
            rotate(xyz, 0, angle, local.offsetX, local.offsetY, local.offsetZ);
            normal = axis(xyz[0], xyz[1], xyz[2]);
            for (int i = 0; i < 4; ++i) {
                int corner = CORNERS[side.ordinal()][(i + face.rotation / 90) & 3];
                float x = ((corner & 1) == 0 ? element.from : element.to)[0];
                float y = ((corner & 2) == 0 ? element.from : element.to)[1];
                float z = ((corner & 4) == 0 ? element.from : element.to)[2];
                if (element.rotation != null) {
                    // The portable display is tilted at its hinge.
                    Rotation hinge = element.rotation;
                    double radians = Math.toRadians(hinge.angle);
                    float dy = y - hinge.origin[1];
                    float dz = z - hinge.origin[2];
                    y = hinge.origin[1] + (float) (dy * Math.cos(radians) - dz * Math.sin(radians));
                    z = hinge.origin[2] + (float) (dy * Math.sin(radians) + dz * Math.cos(radians));
                }
                if (portableDisk) {
                    float previousX = x;
                    x = z;
                    y -= 12;
                    z = 16 - previousX + 9;
                }
                rotate(xyz, i * 3, angle, (x - 8) / 16, (y - 8) / 16, (z - 8) / 16);
            }
            u0 = face.uv[0];
            v0 = face.uv[1];
            u1 = face.uv[2];
            v1 = face.uv[3];
        }

        private static ForgeDirection axis(float x, float y, float z) {
            for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (x == side.offsetX && y == side.offsetY && z == side.offsetZ) return side;
            }
            throw new IllegalArgumentException("Invalid face normal");
        }

        void emit(Draw draw, IIcon icon, boolean glow, int ledIndex) {
            Tessellator t = Tessellator.instance;
            draw.light(t, normal, shade, glow);
            // Each LED state gets half the sprite in both axes, preserving its color through mip level four.
            int du = (ledIndex & 1) * 8;
            int dv = (ledIndex >> 1) * 8;
            float left = icon.getInterpolatedU(u0 + du);
            float right = icon.getInterpolatedU(u1 + du);
            float top = icon.getInterpolatedV(v0 + dv);
            float bottom = icon.getInterpolatedV(v1 + dv);
            for (int i = 0; i < 4; ++i) {
                float a = xyz[i * 3] + draw.offset[0] + .5F;
                float b = xyz[i * 3 + 1] + draw.offset[1] + .5F;
                float c = xyz[i * 3 + 2] + draw.offset[2] + .5F;
                float u = i < 2 ? left : right;
                float v = i == 0 || i == 3 ? top : bottom;
                if (draw.override != null) {
                    // Project breaking cracks across the whole block instead of copying individual atlas patches.
                    u = icon.getInterpolatedU(clampUV(switch (normal) {
                        case NORTH -> 1 - a;
                        case EAST -> 1 - c;
                        case WEST -> c;
                        default -> a;
                    }));
                    v = icon.getInterpolatedV(clampUV(switch (normal) {
                        case UP -> c;
                        case DOWN -> 1 - c;
                        default -> 1 - b;
                    }));
                }
                t.addVertexWithUV(draw.x + (double) a, draw.y + (double) b, draw.z + (double) c, u, v);
            }
        }

        private static double clampUV(float position) {
            return 16 * Math.max(0, Math.min(1, position));
        }
    }

    private static final class Model {

        Element[] elements;
    }

    private static final class Element {

        float[] from = new float[3];
        float[] to = { 16, 16, 16 };
        boolean shade = true;
        Rotation rotation;
        Map<String, Face> faces;
    }

    private static final class Rotation {

        float[] origin;
        float angle;
    }

    private static final class Face {

        String texture;
        float[] uv = { 0, 0, 16, 16 };
        int rotation;
    }
}
