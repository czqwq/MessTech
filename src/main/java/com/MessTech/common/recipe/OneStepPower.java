package com.MessTech.common.recipe;

/** Fits a flattened circuit's nominal energy bill into GT's two signed int recipe fields. */
final class OneStepPower {

    final int ticks;
    final int eut;

    OneStepPower(long duration, long peakEUt, long maxTierEUt) {
        duration = Math.max(1, duration);
        peakEUt = Math.max(1, peakEUt);
        if (peakEUt > Integer.MAX_VALUE) {
            // If even the total overflows long, it cannot fit in a pair of positive ints either.
            long total = Math.multiplyExact(duration, peakEUt);
            duration = 1 + (total - 1) / maxTierEUt;
            peakEUt = 1 + (total - 1) / duration;
        }
        ticks = Math.toIntExact(duration);
        eut = Math.toIntExact(peakEUt);
    }
}
