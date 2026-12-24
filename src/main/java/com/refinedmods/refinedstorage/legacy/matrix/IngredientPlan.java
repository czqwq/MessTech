package com.refinedmods.refinedstorage.legacy.matrix;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.RSKey;

/** Match up to nine overlapping ore-dictionary ingredient lists against a single stock snapshot. */
record IngredientPlan(RSKey[] keys, int amount) {

    /**
     * Reuse ingredients from the matrix before evacuating incompatible stacks. Even with no space in either
     * destination, a permutation of the ingredients already on the grid can still satisfy the recipe.
     * Only the array changes. The caller's live stacks are left untouched until the new layout is applied.
     */
    void arrange(ItemStack[] stacks) {
        for (int i = 0; i < keys.length; i++) {
            RSKey key = keys[i];
            if (key == null || key.sameItem(stacks[i])) continue;
            for (int j = 0; j < keys.length; j++) {
                if (key.equals(keys[j]) || !key.sameItem(stacks[j])) continue;
                ItemStack displaced = stacks[i];
                stacks[i] = stacks[j];
                stacks[j] = displaced;
                break;
            }
        }
        for (int i = 0; i < keys.length; i++) {
            RSKey key = keys[i];
            if (key == null || stacks[i] != null && !key.sameItem(stacks[i])) continue;
            int present = stacks[i] == null ? 0 : stacks[i].stackSize;
            int wanted = Math.min(amount, key.limit());
            for (int j = 0; j < keys.length && present < wanted; j++) {
                ItemStack source = stacks[j];
                if (i == j || !key.sameItem(source)) continue;
                int reserve = key.equals(keys[j]) ? wanted : 0;
                int moved = Math.min(wanted - present, source.stackSize - reserve);
                if (moved <= 0) continue;
                stacks[j] = source.stackSize == moved ? null : key.item(source.stackSize - moved);
                present += moved;
                stacks[i] = key.item(present);
            }
        }
    }

    static IngredientPlan choose(List<List<RSKey>> alternatives, ToIntFunction<RSKey> available, boolean max) {
        return choose(alternatives, available, max, true);
    }

    static IngredientPlan choose(List<List<RSKey>> alternatives, ToIntFunction<RSKey> available, boolean max,
        boolean keepMissing) {
        return choose(alternatives, available, max ? 64 : 1, keepMissing);
    }

    static IngredientPlan choose(List<List<RSKey>> alternatives, ToIntFunction<RSKey> available, int batches,
        boolean keepMissing) {
        List<List<RSKey>> slots = new ArrayList<>();
        for (List<RSKey> options : alternatives) slots.add(new ArrayList<>(options));
        Map<RSKey, Integer> stock = new HashMap<>();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            List<RSKey> choices = slots.get(i);
            if (choices.isEmpty()) continue;
            order.add(i);
            for (RSKey key : choices) stock.computeIfAbsent(key, available::applyAsInt);
            choices.sort(
                Comparator.<RSKey>comparingInt(stock::get)
                    .reversed());
        }
        if (order.isEmpty()) return null;
        order.sort(
            Comparator.comparingInt(
                index -> slots.get(index)
                    .size()));
        int low = 1;
        int high = Math.max(1, Math.min(64, batches));
        IngredientPlan result = null;
        while (low <= high) {
            int amount = (low + high) >>> 1;
            RSKey[] assigned = new RSKey[slots.size()];
            boolean all = true;
            for (int index : order) {
                if (!assign(index, amount, slots, stock, assigned, new boolean[slots.size()])) all = false;
            }
            if (all) {
                result = new IngredientPlan(assigned, amount);
                low = amount + 1;
            } else {
                if (amount == 1) {
                    // Ghost patterns also accept missing ingredients. Real transfers only draw what exists.
                    if (keepMissing) {
                        for (int index : order) {
                            if (assigned[index] == null) assigned[index] = slots.get(index)
                                .get(0);
                        }
                    }
                    return new IngredientPlan(assigned, 1);
                }
                high = amount - 1;
            }
        }
        return result;
    }

    private static boolean assign(int index, int amount, List<List<RSKey>> slots, Map<RSKey, Integer> stock,
        RSKey[] assigned, boolean[] visited) {
        if (visited[index]) return false;
        visited[index] = true;
        for (RSKey key : slots.get(index)) {
            if (stock.get(key) < amount || key.limit() < amount || key.equals(assigned[index])) continue;
            int needed = amount;
            for (RSKey existing : assigned) {
                if (key.equals(existing)) needed += amount;
            }
            if (needed <= stock.get(key)) {
                assigned[index] = key;
                return true;
            }
        }
        // A flexible earlier choice can release a scarce material for this cell.
        for (RSKey key : slots.get(index)) {
            if (key.equals(assigned[index])) continue;
            for (int i = 0; i < assigned.length; i++) {
                if (key.equals(assigned[i]) && assign(i, amount, slots, stock, assigned, visited)) {
                    assigned[index] = key;
                    return true;
                }
            }
        }
        return false;
    }
}
