package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;

import java.util.Arrays;

import it.unimi.dsi.fastutil.longs.LongArrayList;

/** Surface of the actual blueprint. Expand at most 16 x height x 16 blocks plus a one-block halo. */
final class TardisPreviewMesh {

    private static final int ROW = 18;
    private static final int PLANE = ROW * ROW;
    // Forge side order: down, up, north, south, west, east.
    private static final int[] NORMAL = { -PLANE, PLANE, -ROW, ROW, -1, 1 };
    private static final int[] U = { 1, 1, 1, 1, ROW, ROW };
    private static final int[] V = { ROW, ROW, PLANE, PLANE, PLANE, PLANE };

    final int[] counts = new int[CONTROLLER];
    final int[] samples = new int[CONTROLLER];
    final LongArrayList[] faces = new LongArrayList[CONTROLLER];
    final int layer;

    TardisPreviewMesh(TardisBlueprint plan, int layer) {
        this.layer = layer;
        int height = layer < 0 ? plan.height : 1;
        byte[] cells = new byte[(height + 2) * PLANE];
        byte[] covered = new byte[cells.length];
        for (int id = 1; id < CONTROLLER; id++) faces[id] = new LongArrayList();
        for (int z = 0; z < plan.width; z += 16) {
            for (int x = 0; x < plan.width; x += 16) {
                Arrays.fill(cells, (byte) 0);
                Arrays.fill(covered, (byte) 0);
                for (int v = 0; v < ROW; v++) {
                    for (int u = 0; u < ROW; u++) {
                        plan.previewColumn(
                            x + u - 1 - plan.radius,
                            z + v - 1 - plan.radius,
                            cells,
                            PLANE + v * ROW + u,
                            PLANE,
                            layer);
                    }
                }
                for (int y = 0; y < height; y++) {
                    for (int v = 1; v <= 16; v++) {
                        int p = (y + 1) * PLANE + v * ROW + 1;
                        for (int u = 1; u <= 16; u++, p++) {
                            int id = cells[p];
                            if (id <= 0 || id >= CONTROLLER) continue;
                            // 11 bits each for x and z, 8 for y, followed by side and rectangle dimensions.
                            int pos = x + u - 1 | (z + v - 1) << 11 | (layer < 0 ? y : layer) << 22;
                            if (counts[id]++ == 0) samples[id] = pos;
                            for (int side = 0; side < 6; side++) {
                                if ((covered[p] & (1 << side)) != 0 || cells[p + NORMAL[side]] != 0) continue;
                                merge(
                                    cells,
                                    covered,
                                    p,
                                    id,
                                    side,
                                    pos,
                                    17 - (side < 4 ? u : v),
                                    side < 2 ? 17 - v : height - y);
                            }
                        }
                    }
                }
            }
        }
    }

    private void merge(byte[] cells, byte[] covered, int p, int id, int side, long pos, int maxU, int maxV) {
        int du = U[side], dv = V[side], normal = NORMAL[side], bit = 1 << side;
        int width = 1, height = 1;
        while (width < maxU) {
            int i = p + width * du;
            if (cells[i] != id || cells[i + normal] != 0 || (covered[i] & bit) != 0) break;
            width++;
        }
        rows: while (height < maxV) {
            int i = p + height * dv;
            for (int u = 0; u < width; u++, i += du) {
                if (cells[i] != id || cells[i + normal] != 0 || (covered[i] & bit) != 0) break rows;
            }
            height++;
        }
        for (int v = 0; v < height; v++) {
            for (int u = 0; u < width; u++) covered[p + v * dv + u * du] |= (byte) bit;
        }
        faces[id].add(pos | (long) side << 30 | (long) width << 33 | (long) height << 38);
    }
}
