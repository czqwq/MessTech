package com.MessTech.common.machine.tardis;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;

/** Shared column index over the vertical runs exported by docs/tardis/export-blueprint.cjs. */
final class TardisBlueprint {

    static final int CONTROLLER = 22;

    final int radius;
    final int width;
    final int height;
    final int blocks;
    final int controllerY;
    final int controllerZ;
    final int eyeY;
    final int side;
    final int chunkCount;
    final String controllerKey;
    private final int[] order;
    private final int[] columns;
    private final byte[] runs;
    private final int[] counts = new int[27];

    // Only the registered prototypes load a blueprint. Placed controllers share their prototype's index.
    static TardisBlueprint standard() {
        return new TardisBlueprint(
            "tardis-standard.bin.gz",
            128,
            161,
            852_191,
            14,
            41,
            71,
            "machine.tardis.structure.controller");
    }

    static TardisBlueprint legacy() {
        return new TardisBlueprint(
            "tardis.bin.gz",
            512,
            249,
            9_836_041,
            22,
            61,
            110,
            "machine.tardis.legacy.controller");
    }

    private TardisBlueprint(String file, int radius, int height, int blocks, int controllerY, int controllerZ, int eyeY,
        String controllerKey) {
        this.radius = radius;
        this.width = radius * 2 + 1;
        this.height = height;
        this.blocks = blocks;
        this.controllerY = controllerY;
        this.controllerZ = controllerZ;
        this.eyeY = eyeY;
        this.controllerKey = controllerKey;
        side = 2 * radius / 16 + 1;
        chunkCount = side * side;
        order = IntStream.range(0, chunkCount)
            .boxed()
            .sorted(Comparator.comparingInt(this::radiusSquared))
            .mapToInt(Integer::intValue)
            .toArray();
        columns = new int[width * width];
        try (InputStream resource = TardisBlueprint.class.getResourceAsStream("/assets/messtech/structures/" + file)) {
            if (resource == null) throw new IOException("Missing TARDIS blueprint " + file);
            try (DataInputStream input = new DataInputStream(new GZIPInputStream(resource))) {
                if (input.readInt() != 0x54444231 || input.readInt() != blocks) {
                    throw new IOException("Invalid TDB1 header");
                }
                int length = input.readInt();
                if (length < columns.length || length > columns.length + 3 * blocks) {
                    throw new IOException("Bad TDB1 size");
                }
                runs = new byte[length];
                input.readFully(runs);
                if (input.read() != -1) throw new IOException("Trailing blueprint data");
                indexColumns();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load " + file, e);
        }
    }

    private int radiusSquared(int index) {
        int x = index % side - side / 2;
        int z = index / side - side / 2;
        return x * x + z * z;
    }

    int orderedChunk(int position) {
        return order[position];
    }

    private void indexColumns() throws IOException {
        int length = runs.length;
        int offset = 0;
        int indexed = 0;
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
                if (start <= previous || end < start || end >= height || id == 0 || id >= counts.length) {
                    throw new IOException("Invalid run at column " + c);
                }
                previous = end;
                counts[id] += end - start + 1;
                indexed += end - start + 1;
            }
        }
        if (offset != length || indexed != blocks
            || counts[CONTROLLER] != 1
            || material(0, controllerY, controllerZ) != CONTROLLER
            || counts[23] != 1
            || material(-9, controllerY, controllerZ) != 23
            || counts[24] != 2
            || material(-6, controllerY, controllerZ) != 24
            || material(-3, controllerY, controllerZ) != 24
            || counts[25] != 1
            || material(4, controllerY, controllerZ) != 25
            || counts[26] != 1
            || material(8, controllerY, controllerZ) != 26
            || material(0, eyeY, 0) != 0) {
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
        if (x < -radius || x > radius || z < -radius || z > radius) return -1;
        return columns[(z + radius) * width + x + radius];
    }

    int material(int x, int y, int z) {
        int i = column(x, z);
        if (i < 0 || y < 0 || y >= height) return 0;
        for (int n = unsigned(i++); n > 0; n--, i += 3) {
            if (y < unsigned(i)) return 0;
            if (y <= unsigned(i + 1)) return unsigned(i + 2);
        }
        return 0;
    }

    // Expand only a preview tile and its one-block border. Empty runs are implicit in the cleared buffer.
    void previewColumn(int x, int z, byte[] cells, int offset, int stride, int layer) {
        if (layer >= 0) {
            cells[offset] = (byte) material(x, layer, z);
            return;
        }
        int i = column(x, z);
        if (i < 0) return;
        for (int n = unsigned(i++); n > 0; n--, i += 3) {
            int end = unsigned(i + 1);
            for (int y = unsigned(i); y <= end; y++) cells[offset + stride * y] = runs[i + 2];
        }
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
        private int bottom;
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

        // Look ahead without committing the construction cursor until the StructureLib walk succeeds.
        Cursor(Cursor source) {
            layout = source.layout;
            originX = source.originX;
            originZ = source.originZ;
            column = source.column;
            remainingRuns = source.remainingRuns;
            next = source.next;
            bottom = source.bottom;
            x = source.x;
            y = source.y;
            z = source.z;
            id = source.id;
        }

        void advance() {
            if (--y < bottom) nextRun();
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
                // Place each column from the top, so each solid block below it does not raise the
                // skylight height map again. This matters especially for columns reaching Y=1023.
                if (next >= 0) {
                    remainingRuns = unsigned(next);
                    next += 1 + remainingRuns * 3;
                }
            }
            remainingRuns--;
            next -= 3;
            bottom = layout.floor() + unsigned(next);
            y = layout.floor() + unsigned(next + 1);
            id = unsigned(next + 2);
        }
    }
}
