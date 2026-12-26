package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER_Y;
import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER_Z;
import static com.MessTech.common.machine.tardis.TardisBlueprint.HEIGHT;
import static com.MessTech.common.machine.tardis.TardisBlueprint.RADIUS;

import java.util.Comparator;
import java.util.stream.IntStream;

/** Normal, unflipped StructureLib facing. (0, 0, 0) is below the rotor, not at the controller. */
record TardisLayout(int centerX, int floor, int centerZ, int dx, int dz) {

    static final int SIDE = 2 * RADIUS / 16 + 1;
    static final int CHUNKS = SIDE * SIDE;
    private static final int[] ORDER = IntStream.range(0, CHUNKS)
        .boxed()
        .sorted(Comparator.comparingInt(TardisLayout::radiusSquared))
        .mapToInt(Integer::intValue)
        .toArray();

    TardisLayout {
        if (Math.abs(dx) + Math.abs(dz) != 1) throw new IllegalArgumentException("Expected horizontal facing");
    }

    static TardisLayout at(int x, int y, int z, int dx, int dz) {
        return new TardisLayout(x - dx * CONTROLLER_Z, y - CONTROLLER_Y, z - dz * CONTROLLER_Z, dx, dz);
    }

    boolean fits(int worldHeight) {
        return floor >= 0 && floor + HEIGHT <= worldHeight
            && centerX - RADIUS >= -30_000_000
            && centerX + RADIUS < 30_000_000
            && centerZ - RADIUS >= -30_000_000
            && centerZ + RADIUS < 30_000_000;
    }

    int worldX(int x, int z) {
        return centerX + dz * x + dx * z;
    }

    int worldZ(int x, int z) {
        return centerZ - dx * x + dz * z;
    }

    int modelX(int x, int z) {
        return dz * (x - centerX) - dx * (z - centerZ);
    }

    int modelZ(int x, int z) {
        return dx * (x - centerX) + dz * (z - centerZ);
    }

    private static int radiusSquared(int index) {
        int x = index % SIDE - SIDE / 2;
        int z = index / SIDE - SIDE / 2;
        return x * x + z * z;
    }

    static int orderedChunk(int position) {
        return ORDER[position];
    }

    int chunkX(int index) {
        return ((centerX - RADIUS) >> 4) + index % SIDE;
    }

    int chunkZ(int index) {
        return ((centerZ - RADIUS) >> 4) + index / SIDE;
    }

    int chunkAt(int x, int z) {
        return ((z >> 4) - chunkZ(0)) * SIDE + (x >> 4) - chunkX(0);
    }
}
