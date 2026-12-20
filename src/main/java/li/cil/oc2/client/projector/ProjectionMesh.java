/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import li.cil.oc2.projector.Framebuffer;

/**
 * Projects onto opaque voxel faces without requiring a second terrain pass or a shader pack's depth texture.
 * The lens is 7/16 of a block in front of the block centre. Its frustum is 12 blocks wide and 9 high at
 * distance 12, rising from the lens. Occluding side faces cast shadows but do not display pixels.
 */
final class ProjectionMesh {

    static final int RANGE = 16;
    static final double LENS = 7.0 / 16.0;
    private static final int WIDTH = Framebuffer.WIDTH;
    private static final int HEIGHT = Framebuffer.HEIGHT;
    private static final double HALF_WIDTH = WIDTH / 2.0;

    final List<Face> faces = new ArrayList<>();
    private final BitSet previous = new BitSet();
    private final BitSet blocks = new BitSet();

    @FunctionalInterface
    interface Occupancy {

        boolean solid(int forward, int right, int up);
    }

    /** All coordinates are relative to the projector centre. Test only voxels intersecting the frustum. */
    void update(Occupancy world) {
        blocks.clear();
        for (int layer = 1; layer <= RANGE; layer++) {
            double back = layer + 0.5 - LENS;
            int side = (int) (0.5 + back * 0.5);
            int top = (int) (0.5 + back * HEIGHT / WIDTH);
            for (int right = -side; right <= side; right++) {
                for (int up = 0; up <= top; up++) {
                    if (world.solid(layer, right, up)) blocks.set((layer << 9) | ((right + 8) << 4) | up);
                }
            }
        }
        if (previous.equals(blocks)) return;
        previous.clear();
        previous.or(blocks);
        faces.clear();
        if (blocks.isEmpty()) return;
        byte[] depth = new byte[WIDTH * HEIGHT];
        int remaining = depth.length;
        int previousLayer = 0;
        for (int id = blocks.nextSetBit(0); id >= 0; id = blocks.nextSetBit(id + 1)) {
            int layer = id >> 9;
            if (previousLayer != layer && remaining == 0) break;
            previousLayer = layer;
            remaining -= cover(depth, layer, ((id >> 4) & 31) - 8, id & 15);
        }
        merge(depth);
    }

    private static int pixel(double edge, int extent) {
        return Math.max(0, Math.min(extent, (int) Math.ceil(edge - 0.5)));
    }

    private static int cover(byte[] depth, int layer, int x, int y) {
        // A ray through texel (u, v) is ((u + 0.5 - WIDTH/2) / WIDTH, (HEIGHT - v - 0.5) / WIDTH, 1).
        double front = layer - 0.5 - LENS;
        double back = front + 1;
        double left = x - 0.5;
        double right = x + 0.5;
        double bottom = y - 0.5;
        double top = y + 0.5;
        int frontLeft = pixel(HALF_WIDTH + WIDTH * left / front, WIDTH);
        int frontRight = pixel(HALF_WIDTH + WIDTH * right / front, WIDTH);
        int first = pixel(HEIGHT - WIDTH * top / front, HEIGHT);
        int end = pixel(HEIGHT - WIDTH * bottom / back, HEIGHT);
        int covered = 0;
        for (int v = first; v < end; v++) {
            double slope = (HEIGHT - v - 0.5) / WIDTH;
            double near = Math.max(front, bottom / slope);
            double far = Math.min(back, top / slope);
            if (near > far) continue;
            int from = pixel(HALF_WIDTH + WIDTH * left / (left < 0 ? near : far), WIDTH);
            int to = pixel(HALF_WIDTH + WIDTH * right / (right > 0 ? near : far), WIDTH);
            for (int u = from; u < to; u++) {
                int index = v * WIDTH + u;
                if (depth[index] == 0) {
                    covered++;
                    depth[index] = (byte) -layer;
                }
                // A face in this same layer may be closer than the side of the previous voxel.
                if (depth[index] == -layer && near == front && u >= frontLeft && u < frontRight) {
                    depth[index] = (byte) layer;
                }
            }
        }
        return covered;
    }

    /** Merge coplanar runs, including adjacent blocks. A flat wall becomes one textured quad. */
    private void merge(byte[] depth) {
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int layer = depth[y * WIDTH + x];
                if (layer <= 0) continue;
                int right = x + 1;
                while (right < WIDTH && depth[y * WIDTH + right] == layer) right++;
                int bottom = y + 1;
                while (bottom < HEIGHT && matches(depth, bottom, x, right, layer)) {
                    Arrays.fill(depth, bottom * WIDTH + x, bottom * WIDTH + right, (byte) 0);
                    bottom++;
                }
                faces.add(new Face(x, y, right, bottom, layer));
                x = right - 1;
            }
        }
    }

    private static boolean matches(byte[] depth, int y, int left, int right, int layer) {
        int base = y * WIDTH;
        for (int x = left; x < right; x++) {
            if (depth[base + x] != layer) return false;
        }
        return true;
    }

    static final class Face {

        final double left, right, top, bottom, distance;
        final double u0, u1, v0, v1;
        final int alpha;

        Face(int x0, int y0, int x1, int y1, int layer) {
            distance = layer - 0.5;
            double depth = distance - LENS;
            left = (x0 - HALF_WIDTH) * depth / WIDTH;
            right = (x1 - HALF_WIDTH) * depth / WIDTH;
            top = (HEIGHT - y0) * depth / WIDTH;
            bottom = (HEIGHT - y1) * depth / WIDTH;
            u0 = x0 / (double) WIDTH;
            u1 = x1 / (double) WIDTH;
            v0 = y0 / (double) HEIGHT;
            v1 = y1 / (double) HEIGHT;
            alpha = (int) (232 * Math.min(1.0, (RANGE - depth) / 4.0));
        }
    }
}
