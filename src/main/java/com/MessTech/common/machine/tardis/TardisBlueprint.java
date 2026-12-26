package com.MessTech.common.machine.tardis;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.zip.GZIPInputStream;

/** Shared column index over the vertical runs exported by docs/tardis/export-blueprint.cjs. */
final class TardisBlueprint {

    static final int RADIUS = 512;
    static final int WIDTH = RADIUS * 2 + 1;
    static final int HEIGHT = 249;
    static final int BLOCKS = 9_836_041;
    static final int CONTROLLER = 22;
    static final int CONTROLLER_Y = 22;
    static final int CONTROLLER_Z = 61;
    static final int EYE_Y = 110;

    private final int[] columns = new int[WIDTH * WIDTH];
    private final byte[] runs;
    private final int[] counts = new int[27];

    private static class Holder {

        private static final TardisBlueprint INSTANCE = load();
    }

    static TardisBlueprint get() {
        return Holder.INSTANCE;
    }

    private static TardisBlueprint load() {
        try (InputStream resource = TardisBlueprint.class
            .getResourceAsStream("/assets/messtech/structures/tardis.bin.gz")) {
            if (resource == null) throw new IOException("Missing TARDIS blueprint");
            try (DataInputStream input = new DataInputStream(new GZIPInputStream(resource))) {
                return new TardisBlueprint(input);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    TardisBlueprint(DataInputStream input) throws IOException {
        if (input.readInt() != 0x54444231 || input.readInt() != BLOCKS) throw new IOException("Invalid TDB1 header");
        int length = input.readInt();
        if (length < columns.length || length > columns.length + 3 * BLOCKS) throw new IOException("Bad TDB1 size");
        runs = new byte[length];
        input.readFully(runs);
        if (input.read() != -1) throw new IOException("Trailing blueprint data");
        int offset = 0;
        int blocks = 0;
        for (int c = 0; c < columns.length; c++) {
            if (offset >= length) throw new IOException("Truncated column");
            columns[c] = offset;
            int n = unsigned(offset++);
            if (offset + 3 * n > length) throw new IOException("Truncated run");
            int previous = -1;
            for (int i = 0; i < n; i++) {
                int start = unsigned(offset++);
                int end = unsigned(offset++);
                int id = unsigned(offset++);
                if (start <= previous || end < start || end >= HEIGHT || id == 0 || id >= counts.length) {
                    throw new IOException("Invalid run at column " + c);
                }
                previous = end;
                counts[id] += end - start + 1;
                blocks += end - start + 1;
            }
        }
        if (offset != length || blocks != BLOCKS || material(0, CONTROLLER_Y, CONTROLLER_Z) != CONTROLLER) {
            throw new IOException("TARDIS dimensions or controller mismatch");
        }
    }

    int count(int id) {
        return counts[id];
    }

    private int unsigned(int i) {
        return runs[i] & 255;
    }

    private int column(int x, int z) {
        if (x < -RADIUS || x > RADIUS || z < -RADIUS || z > RADIUS) return -1;
        return columns[(z + RADIUS) * WIDTH + x + RADIUS];
    }

    int material(int x, int y, int z) {
        int i = column(x, z);
        if (i < 0 || y < 0 || y >= HEIGHT) return 0;
        for (int n = unsigned(i++); n > 0; n--, i += 3) {
            if (y < unsigned(i)) return 0;
            if (y <= unsigned(i + 1)) return unsigned(i + 2);
        }
        return 0;
    }

    /**
     * Allocation-free iteration within one real world chunk. The caller only advances after a successful
     * check or placement, so a failed placement can be retried without searching the entire prefix.
     */
    final class Cursor {

        private final TardisLayout layout;
        private final int originX;
        private final int originZ;
        private int column;
        private int remainingRuns;
        private int next;
        private int end;
        int x;
        int y;
        int z;
        int id;

        Cursor(TardisLayout layout, int chunk) {
            this.layout = layout;
            originX = layout.chunkX(chunk) << 4;
            originZ = layout.chunkZ(chunk) << 4;
            nextRun();
        }

        void advance() {
            if (++y > end) nextRun();
        }

        private void nextRun() {
            while (remainingRuns == 0) {
                if (column == 256) {
                    id = 0;
                    return;
                }
                x = originX + (column & 15);
                z = originZ + (column >> 4);
                column++;
                next = column(layout.modelX(x, z), layout.modelZ(x, z));
                if (next >= 0) remainingRuns = unsigned(next++);
            }
            remainingRuns--;
            y = layout.floor() + unsigned(next++);
            end = layout.floor() + unsigned(next++);
            id = unsigned(next++);
        }
    }
}
