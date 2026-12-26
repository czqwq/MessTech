package com.MessTech.common.machine.mega;

/**
 * Power planning for the two machines whose work is computed dynamically rather than represented by a GTRecipe.
 * Each step quadruples EU/t. Divide the time by as much of four as the tick clock can represent exactly, then put
 * the remaining factor into parallel work. Thus EU/t * ticks / parallel is invariant even at the tick boundary.
 */
final class MegaCycle {

    // TST 0.8.0 EcoSphereModeSupport + EcoSphereUpgradeResult with SPEED (20 t per operation).
    // Five growth operations in 96 ticks vs 100 ticks. Breeding processes one seed in the same interval.
    static final int PLANT_EUT = 30;
    static final int TICKS = 96;
    static final int GROWTH_BATCH = 5;
    static final int CIRCUIT_PARALLEL = 18;
    static final int EEC_COPIES = 5;
    static final int EEC_TICKS = 76;

    final long eut;
    final int ticks;
    final int parallel;

    private MegaCycle(long eut, int ticks, int parallel) {
        this.eut = eut;
        this.ticks = ticks;
        this.parallel = parallel;
    }

    static MegaCycle plan(long available, long baseEUt, int baseTicks, int maxParallel) {
        if (baseEUt <= 0 || available < baseEUt || baseTicks < 1 || maxParallel < 1) return null;
        long eut = baseEUt;
        int ticks = baseTicks;
        int parallel = 1;
        while (eut <= available / 4) {
            int divisor = Math.min(4, Integer.lowestOneBit(ticks));
            int gain = 4 / divisor;
            if (parallel > maxParallel / gain) break;
            parallel *= gain;
            ticks /= divisor;
            eut *= 4;
        }
        return new MegaCycle(eut, ticks, parallel);
    }

    /** The largest complete overclock that can use this many work units. */
    static MegaCycle plants(long available, int limit) {
        return plan(available, PLANT_EUT, TICKS, limit);
    }

    /**
     * At IV a normal 55-tick mob in TST DirectedMobClonerMode has 256 * 15125 / 1024 / 55^2 = 1.25
     * nominal rolls per 20 ticks with SPEED. Five copies take 76 instead of 80 ticks here. Scale slower
     * rolls and batches by their actual native time, not by a fixed mob HP assumption.
     */
    static MegaCycle evolution(long available, long nativeEUt, int nativeTicks, int maxCopies) {
        if (nativeTicks < 1) return null;
        long ticks = ((long) nativeTicks * EEC_TICKS + 19) / 20;
        if (ticks > Integer.MAX_VALUE) return null;
        MegaCycle cycle = plan(available, nativeEUt, (int) ticks, maxCopies / EEC_COPIES);
        return cycle == null ? null : new MegaCycle(cycle.eut, cycle.ticks, cycle.parallel * EEC_COPIES);
    }
}
