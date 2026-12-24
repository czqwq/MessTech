package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.matrix.GridMatrix;

/** One craft's missing ingredients after allocating shared stock to all occupied slots. */
record CraftingIngredients(RSKey[] available, RSKey[] missing) {

    static final int OPTIONS = 64;

    static List<RSKey> rank(Set<RSKey> keys, ToLongFunction<RSKey> count, Predicate<RSKey> craftable) {
        List<RSKey> ranked = new ArrayList<>(keys);
        // Keep the displayed variant first for ties. Never truncate a craftable alternative in favor
        // of an unavailable one when a broad ore-dictionary entry exceeds the matrix packet limit.
        ranked.sort(Comparator.comparingLong((RSKey key) -> {
            long amount = count.applyAsLong(key);
            return amount > 0 || craftable.test(key) ? amount : -1;
        })
            .reversed());
        return ranked.size() <= OPTIONS ? ranked : new ArrayList<>(ranked.subList(0, OPTIONS));
    }

    static CraftingIngredients preview(List<List<RSKey>> cells, ToLongFunction<RSKey> count,
        Predicate<RSKey> craftable) {
        RSKey[] available = GridMatrix
            .previewIngredients(cells, key -> (int) Math.min(Integer.MAX_VALUE, count.applyAsLong(key)));
        RSKey[] missing = new RSKey[cells.size()];
        for (int i = 0; i < missing.length; i++) {
            if (available[i] != null) continue;
            for (RSKey key : cells.get(i)) {
                if (craftable.test(key)) {
                    missing[i] = key;
                    break;
                }
            }
        }
        return new CraftingIngredients(available, missing);
    }

    boolean present(int cell) {
        return available[cell] != null;
    }

    RSKey request(int cell) {
        return missing[cell];
    }
}
