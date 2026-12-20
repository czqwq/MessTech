package com.MessTech.common.recipe;

import java.util.HashMap;
import java.util.Map;

/** Unused components from completed production steps within a single flattened recipe. */
final class OneStepStock<C> {

    private final Map<C, Long> available = new HashMap<>();

    /** Spend available stock and return only the quantity that still needs to be produced. */
    long take(C component, long requested) {
        long stored = available.getOrDefault(component, 0L);
        if (stored > requested) {
            available.put(component, stored - requested);
            return 0;
        }
        available.remove(component);
        return requested - stored;
    }

    void credit(C component, int perRun, long runs) {
        available.merge(component, Math.multiplyExact((long) perRun, runs), Math::addExact);
    }

    static long runsFor(long needed, int perRun) {
        return needed / perRun + (needed % perRun == 0 ? 0 : 1);
    }
}
