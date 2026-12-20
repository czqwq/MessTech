package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

@FunctionalInterface
public interface CraftingCalculator {
    <T> void calculate(ResourceKey resource, long amount, CraftingCalculatorListener<T> listener,
                       CancellationToken cancellationToken) throws CancellationException;
}
