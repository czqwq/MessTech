package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.autocrafting.Ingredient;
import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepository;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

class CraftingTree<T> {

    // Each ingredient can recurse through several stack frames. The server must also bound acyclic chains.
    private static final int MAX_PATTERN_DEPTH = 128;

    private final Pattern pattern;
    private final Amount amount;
    private final PatternRepository patternRepository;
    private final CraftingCalculatorListener<T> listener;
    private final Set<Pattern> activePatterns;
    private CraftingState craftingState;

    private CraftingTree(final Pattern pattern, final CraftingState craftingState, final Amount amount,
        final PatternRepository patternRepository, final CraftingCalculatorListener<T> listener,
        final Set<Pattern> activePatterns) {
        this.pattern = pattern;
        this.craftingState = craftingState;
        this.amount = amount;
        this.patternRepository = patternRepository;
        this.listener = listener;
        this.activePatterns = activePatterns;
    }

    static <T> CraftingTree<T> root(final Pattern pattern, final CraftingState craftingState, final Amount amount,
        final PatternRepository patternRepository, final CraftingCalculatorListener<T> listener) {
        return new CraftingTree<>(pattern, craftingState, amount, patternRepository, listener, new HashSet<>());
    }

    static <T> CraftingTree<T> child(final Pattern pattern, final CraftingState parentState, final ResourceKey resource,
        final Amount amount, final PatternRepository patternRepository, final CraftingCalculatorListener<T> listener,
        final Set<Pattern> activePatterns) {
        final CraftingCalculatorListener<T> childListener = listener.childCalculationStarted(pattern, resource, amount);
        final CraftingState childState = parentState.copy();
        return new CraftingTree<>(pattern, childState, amount, patternRepository, childListener, activePatterns);
    }

    CalculationResult calculate(final CancellationToken cancellationToken) throws CancellationException {
        if (cancellationToken.isCancelled() || activePatterns.size() >= MAX_PATTERN_DEPTH) {
            throw new CancellationException();
        }
        if (!activePatterns.add(pattern)) {
            throw new PatternCycleDetectedException(pattern);
        }
        try {
            return calculateIngredients(cancellationToken);
        } finally {
            // A failed branch must not mark its patterns as active on a sibling route.
            activePatterns.remove(pattern);
        }
    }

    private CalculationResult calculateIngredients(final CancellationToken cancellationToken)
        throws CancellationException {
        CalculationResult result = CalculationResult.SUCCESS;
        final List<Ingredient> ingredients = pattern.layout()
            .ingredients();
        final List<Integer> order = ingredientOrder(ingredients);
        for (int i = 0; i < ingredients.size(); ++i) {
            final int ingredientIndex = order == null ? i : order.get(i);
            final Ingredient ingredient = ingredients.get(ingredientIndex);
            final IngredientState ingredientState = new IngredientState(ingredient, craftingState);
            // A single processing pattern may contain many distinct, externally stored ingredients.
            if (cancellationToken.isCancelled()) throw new CancellationException();
            final CalculationResult ingredientResult = calculateIngredient(
                ingredientIndex,
                ingredientState,
                cancellationToken);
            if (ingredientResult == CalculationResult.MISSING_RESOURCES) {
                result = CalculationResult.MISSING_RESOURCES;
                if (!listener.requiresFullMissingResourcesCalculation()) {
                    break; // exit early, this subtree does not succeed
                }
            }
        }
        craftingState.addOutputsToInternalStorage(pattern, amount);
        return result;
    }

    // Reserve a later exact input before an earlier flexible slot can consume the only matching item.
    // Keep layout indices intact: task snapshots and machine deliveries still use the original slots.
    private static @Nullable List<Integer> ingredientOrder(List<Ingredient> ingredients) {
        Set<ResourceKey> flexible = null;
        List<Integer> order = null;
        int reserved = 0;
        for (int i = 0; i < ingredients.size(); i++) {
            List<ResourceKey> choices = ingredients.get(i)
                .inputs();
            if (choices.size() > 1) {
                if (flexible == null) flexible = new HashSet<>();
                flexible.addAll(choices);
            } else if (flexible != null && flexible.contains(choices.get(0))) {
                if (order == null) {
                    order = new ArrayList<>(ingredients.size());
                    for (int j = 0; j < i; j++) order.add(j);
                }
                order.add(reserved++, i);
                continue;
            }
            if (order != null) order.add(i);
        }
        return order;
    }

    private CalculationResult calculateIngredient(final int ingredientIndex, final IngredientState ingredientState,
        final CancellationToken cancellationToken) throws CancellationException {
        CraftingState.ResourceState resourceState = ingredientState.get();
        long remaining = Amount.multiply(ingredientState.amount(), amount.iterations());
        while (remaining > 0) {
            if (resourceState.isInInternalStorage()) {
                final long toTake = Math.min(remaining, resourceState.inInternalStorage());
                craftingState.extractFromInternalStorage(resourceState.resource(), toTake);
                listener.ingredientUsed(pattern, ingredientIndex, resourceState.resource(), toTake);
                remaining -= toTake;
            }
            if (remaining > 0 && resourceState.isInStorage()) {
                final long toTake = Math.min(remaining, resourceState.inStorage());
                craftingState.extractFromStorage(resourceState.resource(), toTake);
                listener.ingredientExtractedFromStorage(resourceState.resource(), toTake);
                listener.ingredientUsed(pattern, ingredientIndex, resourceState.resource(), toTake);
                remaining -= toTake;
            }
            if (remaining > 0) {
                final CraftingState.ResourceState newState = tryCalculateChild(
                    ingredientState,
                    resourceState,
                    remaining,
                    cancellationToken);
                if (newState == null) {
                    craftingState.extractFromInternalStorage(resourceState.resource(), remaining);
                    listener.ingredientUsed(pattern, ingredientIndex, resourceState.resource(), remaining);
                    return CalculationResult.MISSING_RESOURCES;
                } else {
                    resourceState = newState;
                }
            }
        }
        return CalculationResult.SUCCESS;
    }

    private CraftingState.@Nullable ResourceState tryCalculateChild(final IngredientState ingredientState,
        final CraftingState.ResourceState resourceState, final long remaining,
        final CancellationToken cancellationToken) throws CancellationException {
        final Collection<Pattern> childPatterns = patternRepository.getByOutput(resourceState.resource());
        if (!childPatterns.isEmpty()) {
            try {
                return calculateChild(ingredientState, remaining, childPatterns, resourceState, cancellationToken);
            } catch (PatternCycleDetectedException cycle) {
                return ingredientState.cycle()
                    .orElseThrow(() -> cycle);
            }
        }
        return ingredientState.cycle()
            .orElseGet(() -> {
                listener.ingredientsExhausted(resourceState.resource(), remaining);
                return null;
            });
    }

    private CraftingState.@Nullable ResourceState calculateChild(final IngredientState ingredientState,
        final long remaining, final Collection<Pattern> childPatterns, final CraftingState.ResourceState resourceState,
        final CancellationToken cancellationToken) throws CancellationException {
        final ChildCalculationResult<T> result = calculateChild(
            remaining,
            childPatterns,
            resourceState,
            cancellationToken);
        if (result.success) {
            this.craftingState = result.childTree.craftingState;
            final CraftingState.ResourceState updatedResourceState = craftingState
                .getResource(resourceState.resource());
            listener.childCalculationCompleted(result.childTree.listener);
            return updatedResourceState;
        }
        return cycleToNextIngredientOrFail(ingredientState, result);
    }

    private ChildCalculationResult<T> calculateChild(final long remaining, final Collection<Pattern> childPatterns,
        final CraftingState.ResourceState resourceState, final CancellationToken cancellationToken)
        throws CancellationException {
        CraftingTree<T> lastChildTree = null;
        PatternCycleDetectedException cycle = null;
        for (final Pattern childPattern : childPatterns) {
            final Amount childAmount = Amount.of(childPattern, resourceState.resource(), remaining);
            final CraftingTree<T> childTree = child(
                childPattern,
                craftingState,
                resourceState.resource(),
                childAmount,
                patternRepository,
                listener,
                activePatterns);
            final CalculationResult childResult;
            try {
                childResult = childTree.calculate(cancellationToken);
            } catch (PatternCycleDetectedException e) {
                cycle = e;
                continue;
            }
            if (childResult == CalculationResult.MISSING_RESOURCES) {
                lastChildTree = childTree;
                continue;
            }
            return new ChildCalculationResult<>(true, childTree);
        }
        if (lastChildTree == null && cycle != null) throw cycle;
        return new ChildCalculationResult<>(false, requireNonNull(lastChildTree));
    }

    private CraftingState.@Nullable ResourceState cycleToNextIngredientOrFail(final IngredientState ingredientState,
        final ChildCalculationResult<T> childResult) {
        return ingredientState.cycle()
            .orElseGet(() -> {
                this.craftingState = childResult.childTree.craftingState;
                listener.childCalculationCompleted(childResult.childTree.listener);
                return null;
            });
    }

    private record ChildCalculationResult<T> (boolean success, CraftingTree<T> childTree) {}

    enum CalculationResult {
        SUCCESS,
        MISSING_RESOURCES
    }
}
