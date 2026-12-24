package com.refinedmods.refinedstorage.legacy.craft;

import static org.junit.Assert.*;

import java.util.List;
import java.util.UUID;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.Ingredient;
import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepositoryImpl;
import com.refinedmods.refinedstorage.api.autocrafting.calculation.CancellationToken;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreviewCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlan;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlanCraftingCalculatorListener;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageImpl;

public class CraftPlannerTest {

    private enum Key implements ResourceKey {
        INSERT_ONLY,
        AVAILABLE,
        RESULT
    }

    @Test
    public void previewsAndExecutionChooseAccessibleAlternativesWithoutMovingItems() {
        PatternRepositoryImpl patterns = new PatternRepositoryImpl();
        Ingredient input = new Ingredient(1, List.of(Key.INSERT_ONLY, Key.AVAILABLE));
        PatternLayout layout = PatternLayout.external(List.of(input), List.of(new ResourceAmount(Key.RESULT, 1)));
        patterns.add(new Pattern(UUID.randomUUID(), layout), 0);
        var calculator = CraftPlanner.calculator(patterns, new RootStorageImpl() {

            @Override
            public long get(ResourceKey key) {
                return key == Key.INSERT_ONLY ? 100 : 2;
            }

            @Override
            public long extract(ResourceKey key, long amount, Action action, Actor actor) {
                assertEquals(Action.SIMULATE, action);
                return key == Key.INSERT_ONLY ? 0 : 1;
            }
        });
        assertEquals(
            PreviewType.MISSING_RESOURCES,
            PreviewCraftingCalculatorListener.calculatePreview(calculator, Key.RESULT, 2, CancellationToken.NONE)
                .type());
        assertEquals(
            PreviewType.MISSING_RESOURCES,
            TreePreviewCraftingCalculatorListener.calculateTree(calculator, Key.RESULT, 2, CancellationToken.NONE)
                .type());
        TaskPlan plan = TaskPlanCraftingCalculatorListener
            .calculatePlan(calculator, Key.RESULT, 1, CancellationToken.NONE)
            .orElseThrow(AssertionError::new);
        assertEquals(List.of(new ResourceAmount(Key.AVAILABLE, 1)), List.copyOf(plan.initialRequirements()));
    }
}
