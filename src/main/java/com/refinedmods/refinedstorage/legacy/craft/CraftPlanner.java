package com.refinedmods.refinedstorage.legacy.craft;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepository;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CraftingCalculatorImpl;
import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreviewCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlan;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlanCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;

/** Bounded server-thread planning. No live Forge storage, capabilities or recipes are read from a worker. */
final class CraftPlanner {

    static final Preview UNAVAILABLE = new Preview(
        PreviewType.NOT_AVAILABLE,
        Collections.emptyList(),
        Collections.emptyList());
    static final TreePreview TREE_UNAVAILABLE = new TreePreview(
        PreviewType.NOT_AVAILABLE,
        null,
        Collections.emptyList());

    private CraftPlanner() {}

    // Insert-only disks and sided external inventories can advertise resources they will not supply.
    // Evaluate this once per candidate on the server thread, before selecting alternatives and recipes.
    static CraftingCalculatorImpl calculator(PatternRepository patterns, RootStorage storage) {
        return new CraftingCalculatorImpl(patterns, key -> {
            long visible = storage.get(key);
            if (visible <= 0) return 0L;
            long accessible = storage.extract(key, visible, Action.SIMULATE, Actor.EMPTY);
            return Math.max(0L, Math.min(visible, accessible));
        });
    }

    static Preview preview(CraftCatalog catalog, RootStorage storage, RSKey output, long amount) {
        if (!catalog.patterns.getOutputs()
            .contains(output)) return UNAVAILABLE;
        return PreviewCraftingCalculatorListener
            .calculatePreview(calculator(catalog.patterns, storage), output, amount, new Budget());
    }

    static TreePreview tree(CraftCatalog catalog, RootStorage storage, RSKey output, long amount) {
        if (!catalog.patterns.getOutputs()
            .contains(output)) return TREE_UNAVAILABLE;
        return TreePreviewCraftingCalculatorListener
            .calculateTree(calculator(catalog.patterns, storage), output, amount, new Budget());
    }

    static TaskPlan plan(CraftCatalog catalog, RootStorage storage, RSKey output, long amount) {
        if (!catalog.patterns.getOutputs()
            .contains(output)) return null;
        Optional<TaskPlan> result = TaskPlanCraftingCalculatorListener
            .calculatePlan(calculator(catalog.patterns, storage), output, amount, new Budget());
        if (!result.isPresent()) return null;
        TaskPlan plan = result.get();
        if (plan.patterns()
            .size() > RSTaskCodec.MAX_PATTERNS || !safeTotals(plan)) return null;
        // The root's cached view can include insert-only or externally changed resources.
        for (ResourceAmount input : plan.initialRequirements()) {
            if (storage.extract(input.resource(), input.amount(), Action.SIMULATE, Actor.EMPTY) != input.amount()) {
                return null;
            }
        }
        return plan;
    }

    /** Bound every possible accumulation in task inventory, including byproducts absent from the shopping list. */
    static boolean safeTotals(TaskPlan plan) {
        Map<ResourceKey, Long> totals = new HashMap<>();
        try {
            for (ResourceAmount initial : plan.initialRequirements()) add(totals, initial, 1);
            for (Map.Entry<Pattern, TaskPlan.PatternPlan> step : plan.patterns()
                .entrySet()) {
                long n = step.getValue()
                    .iterations();
                if (n <= 0) return false;
                for (ResourceAmount output : step.getKey()
                    .layout()
                    .outputs()) add(totals, output, n);
                for (ResourceAmount byproduct : step.getKey()
                    .layout()
                    .byproducts()) add(totals, byproduct, n);
            }
            return true;
        } catch (ArithmeticException overflow) {
            return false;
        }
    }

    private static void add(Map<ResourceKey, Long> totals, ResourceAmount entry, long n) {
        totals.merge(entry.resource(), Math.multiplyExact(entry.amount(), n), Math::addExact);
    }

    private static final class Budget implements CancellationToken {

        private final long start = System.nanoTime();
        private int remaining = 4096;

        @Override
        public boolean isCancelled() {
            return --remaining < 0 || System.nanoTime() - start > 20_000_000L;
        }

        @Override
        public void cancel() {
            remaining = 0;
        }
    }
}
