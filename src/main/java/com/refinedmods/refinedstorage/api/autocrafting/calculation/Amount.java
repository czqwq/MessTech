package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.core.CoreValidations;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

public record Amount(long iterations, long amountPerIteration) {

    public Amount {
        CoreValidations.validateLargerThanZero(iterations, "Iterations");
        CoreValidations.validateLargerThanZero(amountPerIteration, "Amount per iteration");
    }

    public long getTotal() {
        return multiply(amountPerIteration, iterations);
    }

    // Both factors are positive. A sign check after multiplication misses wraparound to zero or positive values.
    static long multiply(final long perIteration, final long iterations) {
        if (perIteration > Long.MAX_VALUE / iterations) {
            throw new NumberOverflowDuringCalculationException();
        }
        return perIteration * iterations;
    }

    private static long add(final long total, final long amount) {
        if (amount > Long.MAX_VALUE - total) {
            throw new NumberOverflowDuringCalculationException();
        }
        return total + amount;
    }

    static Amount of(final Pattern pattern, final ResourceKey resource, final long requestedAmount) {
        final long amountPerIteration = pattern.layout()
            .outputs()
            .stream()
            .filter(
                output -> output.resource()
                    .equals(resource))
            .mapToLong(ResourceAmount::amount)
            .reduce(0L, Amount::add);
        final long iterations = ((requestedAmount - 1) / amountPerIteration) + 1;
        return new Amount(iterations, amountPerIteration);
    }
}
