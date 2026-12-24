package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import static org.junit.Assert.*;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.Ingredient;
import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepositoryImpl;
import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlan;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlanCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;

public class CraftingFallbackTest {

    private enum Key implements ResourceKey {
        RAW,
        LOOP,
        OTHER,
        PART,
        RESULT
    }

    private final Map<ResourceKey, Long> available = new HashMap<>();
    private final Map<ResourceKey, Integer> reads = new HashMap<>();
    private final PatternRepositoryImpl patterns = new PatternRepositoryImpl();
    private final CraftingCalculatorImpl calculator = new CraftingCalculatorImpl(patterns, new RootStorageImpl() {

        @Override
        public long get(ResourceKey resource) {
            reads.merge(resource, 1, Integer::sum);
            return available.getOrDefault(resource, 0L);
        }

        @Override
        public Collection<ResourceAmount> getAll() {
            throw new AssertionError("A recipe should only look up its ingredients");
        }
    });

    private static Ingredient one(Key... choices) {
        return new Ingredient(1, List.of(choices));
    }

    private Pattern recipe(Key output, Ingredient... inputs) {
        PatternLayout layout = PatternLayout
            .internal(List.of(inputs), List.of(new ResourceAmount(output, 1)), List.of());
        Pattern pattern = new Pattern(UUID.randomUUID(), layout);
        patterns.add(pattern, 0);
        return pattern;
    }

    private Preview preview() {
        return PreviewCraftingCalculatorListener.calculatePreview(calculator, Key.RESULT, 1, CancellationToken.NONE);
    }

    private TaskPlan plan() {
        return TaskPlanCraftingCalculatorListener.calculatePlan(calculator, Key.RESULT, 1, CancellationToken.NONE)
            .orElseThrow(AssertionError::new);
    }

    @Test
    public void cyclicRootRollsBackReservationsAndReadsStockOncePerCalculation() {
        recipe(Key.LOOP, one(Key.LOOP));
        recipe(Key.RESULT, one(Key.RAW), one(Key.LOOP));
        Pattern fallback = recipe(Key.RESULT, one(Key.RAW));
        available.put(Key.RAW, 1L);
        TaskPlan plan = plan();
        assertEquals(fallback, plan.rootPattern());
        assertEquals(
            1,
            plan.patterns()
                .size());
        assertEquals(List.of(new ResourceAmount(Key.RAW, 1)), List.copyOf(plan.initialRequirements()));
        assertEquals(Map.of(Key.RAW, 1, Key.LOOP, 1), reads);
        available.clear();
        assertEquals(PreviewType.MISSING_RESOURCES, preview().type());
    }

    @Test
    public void cyclicChildDoesNotLockSiblingPatternsOrConsumeTheirStock() {
        recipe(Key.RESULT, one(Key.PART), one(Key.OTHER));
        recipe(Key.PART, one(Key.OTHER), one(Key.LOOP));
        recipe(Key.LOOP, one(Key.LOOP));
        Pattern fallback = recipe(Key.PART, one(Key.RAW));
        Pattern other = recipe(Key.OTHER, one(Key.RAW));
        available.put(Key.RAW, 2L);
        TaskPlan plan = plan();
        assertEquals(
            3,
            plan.patterns()
                .size());
        assertEquals(
            1,
            plan.getPattern(fallback)
                .iterations());
        assertEquals(
            1,
            plan.getPattern(other)
                .iterations());
        assertEquals(List.of(new ResourceAmount(Key.RAW, 2)), List.copyOf(plan.initialRequirements()));
        available.put(Key.RAW, 1L);
        assertEquals(PreviewType.MISSING_RESOURCES, preview().type());
    }

    @Test
    public void cyclicAlternativeCanFallBackToAnotherCraftableIngredient() {
        Pattern root = recipe(Key.RESULT, one(Key.LOOP, Key.OTHER));
        recipe(Key.LOOP, one(Key.LOOP));
        recipe(Key.OTHER, one(Key.RAW));
        available.put(Key.RAW, 1L);
        assertEquals(PreviewType.SUCCESS, preview().type());
        assertEquals(
            Map.of(Key.OTHER, 1L),
            plan().getPattern(root)
                .ingredients()
                .get(0));
    }

    @Test
    public void flexibleInputCannotStarveAStrictSlotLaterInTheSamePattern() {
        Pattern root = recipe(Key.RESULT, one(Key.RAW, Key.OTHER), one(Key.RAW));
        available.put(Key.RAW, 1L);
        available.put(Key.OTHER, 1L);
        TaskPlan.PatternPlan step = plan().getPattern(root);
        assertEquals(
            Map.of(Key.OTHER, 1L),
            step.ingredients()
                .get(0));
        assertEquals(
            Map.of(Key.RAW, 1L),
            step.ingredients()
                .get(1));
    }

    @Test
    public void allRoutesCyclicStillReportTheCycle() {
        recipe(Key.RESULT, one(Key.LOOP));
        recipe(Key.LOOP, one(Key.OTHER));
        recipe(Key.OTHER, one(Key.LOOP));
        Preview result = preview();
        assertEquals(PreviewType.CYCLE_DETECTED, result.type());
        assertEquals(List.of(new ResourceAmount(Key.LOOP, 1)), result.outputsOfPatternWithCycle());
        assertFalse(
            TaskPlanCraftingCalculatorListener.calculatePlan(calculator, Key.RESULT, 1, CancellationToken.NONE)
                .isPresent());
    }
}
