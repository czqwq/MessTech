package com.MessTech.common.machine.tardis;

/** Normal, unflipped StructureLib facing. (0, 0, 0) is below the rotor, not at the controller. */
record TardisLayout(TardisBlueprint plan, int centerX, int floor, int centerZ, int dx, int dz) {

    TardisLayout {
        if (Math.abs(dx) + Math.abs(dz) != 1) throw new IllegalArgumentException("Expected horizontal facing");
    }

    static TardisLayout at(TardisBlueprint plan, int x, int y, int z, int dx, int dz) {
        return new TardisLayout(
            plan,
            x - dx * plan.controllerZ,
            y - plan.controllerY,
            z - dz * plan.controllerZ,
            dx,
            dz);
    }

    boolean fits(int worldHeight) {
        return floor >= 0 && floor + plan.height <= worldHeight
            && centerX - plan.radius >= -30_000_000
            && centerX + plan.radius < 30_000_000
            && centerZ - plan.radius >= -30_000_000
            && centerZ + plan.radius < 30_000_000;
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

    TardisBlueprint.Cursor cursor(int index) {
        return plan.new Cursor(this, index);
    }

    int chunkX(int index) {
        return ((centerX - plan.radius) >> 4) + index % plan.side;
    }

    int chunkZ(int index) {
        return ((centerZ - plan.radius) >> 4) + index / plan.side;
    }

    int chunkAt(int x, int z) {
        return ((z >> 4) - chunkZ(0)) * plan.side + (x >> 4) - chunkX(0);
    }
}
