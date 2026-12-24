/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.renderer.Tessellator;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;

import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkDevices;

/** Sagging quadratic cables with camera-facing edges. No persistent client references to tile entities. */
final class NetworkCableRenderer {

    private static final int SEGMENTS = 8;
    private static final double THICKNESS = 0.025;
    private static final double MAX_DISTANCE_SQ = NetworkDevices.CABLE_RENDER_DISTANCE
        * NetworkDevices.CABLE_RENDER_DISTANCE;
    // The client replaces the entire data compound on each description packet. Cache the decoded
    // endpoints between packets, keeping neither the tile nor the world alive after a chunk unload.
    private static final Map<DeviceTile, Endpoints> ENDPOINTS = new WeakHashMap<>();

    private record Endpoints(NBTTagCompound data, List<ChunkCoordinates> peers) {}

    private NetworkCableRenderer() {}

    private static List<ChunkCoordinates> peers(DeviceTile tile) {
        Endpoints endpoints = ENDPOINTS.get(tile);
        if (endpoints == null || endpoints.data != tile.data()) {
            endpoints = new Endpoints(tile.data(), NetworkDevices.connections(tile));
            ENDPOINTS.put(tile, endpoints);
        }
        return endpoints.peers;
    }

    private static boolean peerRenders(World world, DeviceTile tile, ChunkCoordinates peer) {
        if (!world.blockExists(peer.posX, peer.posY, peer.posZ)
            || !(world.getTileEntity(peer.posX, peer.posY, peer.posZ) instanceof DeviceTile other)
            || other.isInvalid()
            || !"network_connector".equals(other.kind())) return false;
        List<ChunkCoordinates> links = peers(other);
        for (int i = 0; i < links.size(); i++) {
            ChunkCoordinates link = links.get(i);
            if (link.posX == tile.xCoord && link.posY == tile.yCoord && link.posZ == tile.zCoord) return true;
        }
        return false;
    }

    static boolean visible(double x, double y, double z, int dx, int dy, int dz) {
        if (dx == 0 && dy == 0 && dz == 0) return false;
        return x * x + y * y + z * z < MAX_DISTANCE_SQ
            || (x + dx) * (x + dx) + (y + dy) * (y + dy) + (z + dz) * (z + dz) < MAX_DISTANCE_SQ;
    }

    static void render(DeviceTile tile, double x, double y, double z, float partialTicks) {
        List<ChunkCoordinates> links = peers(tile);
        if (links.isEmpty()) return;
        World world = tile.getWorldObj();
        boolean started = false;
        Tessellator t = Tessellator.instance;
        try {
            for (int i = 0; i < links.size(); i++) {
                ChunkCoordinates peer = links.get(i);
                int dx = peer.posX - tile.xCoord;
                int dy = peer.posY - tile.yCoord;
                int dz = peer.posZ - tile.zCoord;
                if (!visible(x + 0.5, y + 0.5, z + 0.5, dx, dy, dz)) continue;
                boolean reverse = (dy != 0 ? dy : dz != 0 ? dz : dx) < 0;
                if (reverse && peerRenders(world, tile, peer)) continue;
                if (!started) {
                    t.startDrawingQuads();
                    GL11.glPushAttrib(GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT);
                    started = true;
                    GL11.glDisable(GL11.GL_TEXTURE_2D);
                    GL11.glDisable(GL11.GL_LIGHTING);
                    GL11.glDisable(GL11.GL_CULL_FACE);
                    t.setColorOpaque_F(0, 0.33f, 0.4f);
                }
                cable(t, tile, x + 0.5, y + 0.5, z + 0.5, dx, dy, dz, reverse, partialTicks);
            }
        } finally {
            if (started) {
                try {
                    t.draw();
                } finally {
                    GL11.glPopAttrib();
                }
            }
        }
    }

    private static void cable(Tessellator t, DeviceTile tile, double x, double y, double z, double dx, double dy,
        double dz, boolean reverse, float partialTicks) {
        World world = tile.getWorldObj();
        int originX = tile.xCoord, originY = tile.yCoord, originZ = tile.zCoord;
        if (reverse) {
            // Draw the same curve and swing phase when the usual endpoint's chunk is missing.
            originX += (int) dx;
            originY += (int) dy;
            originZ += (int) dz;
            x += dx;
            y += dy;
            z += dz;
            dx = -dx;
            dy = -dy;
            dz = -dz;
        }
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double hang = 0.1 + 0.4 * Math.min(1, length / 8);
        double swing = 0.05 * Math.min(1, length / 6);
        long phase = originX * 31L + originZ * 73L + originY + (long) (dx * 17 + dz * 41 + dy * 11);
        double angle = ((world.getTotalWorldTime() + phase) % 160 + partialTicks) * Math.PI / 80;
        double sway = swing * Math.cos(angle);
        boolean vertical = dx == 0 && dz == 0;
        double cx = vertical ? swing * Math.sin(angle) : -dz * sway / length;
        double cy = -hang - (vertical ? 0 : swing * (1 + 0.5 * Math.sin(angle * 2)));
        double cz = vertical ? sway : dx * sway / length;
        double leftX = 0, leftY = 0, leftZ = 0, rightX = 0, rightY = 0, rightZ = 0;
        int previousLight = reverse ? world.getLightBrightnessForSkyBlocks(tile.xCoord, tile.yCoord, tile.zCoord, 0)
            : 0;
        for (int i = 0; i <= SEGMENTS; i++) {
            double u = (double) i / SEGMENTS;
            double bend = 2 * u * (1 - u);
            double ax = dx * u + cx * bend;
            double ay = dy * u + cy * bend;
            double az = dz * u + cz * bend;
            double px = x + ax;
            double py = y + ay;
            double pz = z + az;

            // Cross the tangent with the view direction. Fall back to the last edge when looking along the wire.
            double derivative = 2 - 4 * u;
            double tx = dx + cx * derivative;
            double ty = dy + cy * derivative;
            double tz = dz + cz * derivative;
            double nx = tz * py - ty * pz;
            double ny = tx * pz - tz * px;
            double nz = ty * px - tx * py;
            double norm = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (norm < 1e-8) {
                nx = i == 0 ? THICKNESS : (rightX - leftX) * 0.5;
                ny = (rightY - leftY) * 0.5;
                nz = (rightZ - leftZ) * 0.5;
            } else {
                nx *= THICKNESS / norm;
                ny *= THICKNESS / norm;
                nz *= THICKNESS / norm;
            }

            // Looking almost directly along the cable can flip the cross product. Keep the two
            // edges ordered so neighbouring sections never form a bow-tie quad.
            if ((rightX - leftX) * nx + (rightY - leftY) * ny + (rightZ - leftZ) * nz < 0) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            int bx = originX + MathHelper.floor_double(ax + 0.5);
            int by = originY + MathHelper.floor_double(ay + 0.5);
            int bz = originZ + MathHelper.floor_double(az + 0.5);
            int light = world.blockExists(bx, by, bz) ? world.getLightBrightnessForSkyBlocks(bx, by, bz, 0)
                : previousLight;
            if (i > 0) {
                t.setBrightness(previousLight);
                t.addVertex(leftX, leftY, leftZ);
                t.addVertex(rightX, rightY, rightZ);
                t.setBrightness(light);
                t.addVertex(px + nx, py + ny, pz + nz);
                t.addVertex(px - nx, py - ny, pz - nz);
            }
            leftX = px - nx;
            leftY = py - ny;
            leftZ = pz - nz;
            rightX = px + nx;
            rightY = py + ny;
            rightZ = pz + nz;
            previousLight = light;
        }
    }
}
