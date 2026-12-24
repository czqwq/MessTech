package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import static com.refinedmods.refinedstorage.api.autocrafting.calculation.CraftingTree.root;

import java.util.Collection;
import java.util.function.ToLongFunction;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternRepository;
import com.refinedmods.refinedstorage.api.core.CoreValidations;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;

public class CraftingCalculatorImpl implements CraftingCalculator {

    private final PatternRepository patternRepository;
    private final ToLongFunction<ResourceKey> available;

    public CraftingCalculatorImpl(final PatternRepository patternRepository, final RootStorage rootStorage) {
        this(patternRepository, rootStorage::get);
    }

    public CraftingCalculatorImpl(final PatternRepository patternRepository,
        final ToLongFunction<ResourceKey> available) {
        this.patternRepository = patternRepository;
        this.available = available;
    }

    @Override
    public <T> void calculate(final ResourceKey resource, final long amount,
        final CraftingCalculatorListener<T> listener, final CancellationToken cancellationToken)
        throws CancellationException {
        CoreValidations.validateLargerThanZero(amount, "Requested amount must be greater than 0");
        final Collection<Pattern> patterns = patternRepository.getByOutput(resource);
        CraftingCalculatorListener<T> lastChildListener = null;
        PatternCycleDetectedException cycle = null;
        final CraftingState initial = CraftingState.of(available);
        for (final Pattern pattern : patterns) {
            final Amount patternAmount = Amount.of(pattern, resource, amount);
            final long total = patternAmount.getTotal();
            final CraftingCalculatorListener<T> childListener = listener
                .childCalculationStarted(pattern, resource, patternAmount);
            final CraftingTree<T> tree = root(pattern, initial.copy(), patternAmount, patternRepository, childListener);
            childListener.rootCalculationStarted(resource, total);
            final CraftingTree.CalculationResult calculationResult;
            try {
                calculationResult = tree.calculate(cancellationToken);
            } catch (PatternCycleDetectedException e) {
                cycle = e;
                continue;
            }
            if (calculationResult == CraftingTree.CalculationResult.MISSING_RESOURCES) {
                lastChildListener = childListener;
                continue;
            }
            listener.childCalculationCompleted(childListener);
            return;
        }
        if (lastChildListener == null) {
            if (cycle != null) throw cycle;
            throw new IllegalStateException("No pattern found for " + resource);
        }
        listener.childCalculationCompleted(lastChildListener);
    }
}
