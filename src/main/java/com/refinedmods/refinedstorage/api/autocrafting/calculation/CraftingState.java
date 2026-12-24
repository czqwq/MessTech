package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import java.util.HashMap;
import java.util.Map;
import java.util.function.ToLongFunction;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;

class CraftingState {

    private final Stock stock;
    private final Map<ResourceKey, Long> extracted;
    private final MutableResourceList internalStorage;
    private final Map<ResourceKey, Long> plannedAmounts;

    private CraftingState(final Stock stock, final Map<ResourceKey, Long> extracted,
        final MutableResourceList internalStorage, final Map<ResourceKey, Long> plannedAmounts) {
        this.stock = stock;
        this.extracted = extracted;
        this.internalStorage = internalStorage;
        this.plannedAmounts = plannedAmounts;
    }

    void extractFromInternalStorage(final ResourceKey resource, final long amount) {
        internalStorage.remove(resource, amount);
    }

    void extractFromStorage(final ResourceKey resource, final long amount) {
        plannedAmounts.merge(resource, amount, Math::addExact);
        extracted.merge(resource, amount, Math::addExact);
    }

    void addOutputsToInternalStorage(final Pattern pattern, final Amount amount) {
        pattern.layout()
            .outputs()
            .forEach(output -> addOutputToInternalStorage(amount, output));
        // Byproducts are returned to storage, but cannot be used to satisfy the plan's ingredients.
        pattern.layout()
            .byproducts()
            .forEach(output -> countOutput(amount, output));
    }

    private void addOutputToInternalStorage(final Amount amount, final ResourceAmount output) {
        internalStorage.add(output.resource(), countOutput(amount, output));
    }

    // Child branches may consume intermediate items before the next branch crafts the same item again.
    // The executing task merges all of those iterations, and persists one long per resource.
    private long countOutput(final Amount amount, final ResourceAmount output) {
        final long totalAmount = Amount.multiply(output.amount(), amount.iterations());
        plannedAmounts.merge(output.resource(), totalAmount, Math::addExact);
        return totalAmount;
    }

    CraftingState copy() {
        return new CraftingState(
            stock,
            new HashMap<>(extracted),
            internalStorage.copy(),
            new HashMap<>(plannedAmounts));
    }

    static CraftingState of(final ToLongFunction<ResourceKey> available) {
        return new CraftingState(
            new Stock(available),
            new HashMap<>(),
            MutableResourceListImpl.create(),
            new HashMap<>());
    }

    ResourceState getResource(final ResourceKey resource) {
        long available = stock.get(resource) - extracted.getOrDefault(resource, 0L);
        return new ResourceState(resource, available, internalStorage.get(resource));
    }

    // Read each candidate once across all branches of this calculation,
    // without walking unrelated inventories. Only branch-local reservations change while exploring a plan.
    private static final class Stock {

        private final ToLongFunction<ResourceKey> source;
        private final Map<ResourceKey, Long> initial = new HashMap<>();

        private Stock(ToLongFunction<ResourceKey> source) {
            this.source = source;
        }

        private long get(ResourceKey resource) {
            return initial.computeIfAbsent(resource, source::applyAsLong);
        }
    }

    record ResourceState(ResourceKey resource, long inStorage, long inInternalStorage)
        implements Comparable<ResourceState> {

        boolean isInStorage() {
            return inStorage > 0;
        }

        boolean isInInternalStorage() {
            return inInternalStorage > 0;
        }

        @Override
        public int compareTo(final ResourceState o) {
            // o first, we want greater values to come first
            final int storage = Long.compare(o.inStorage, inStorage);
            if (storage == 0) {
                return Long.compare(o.inInternalStorage, inInternalStorage);
            }
            return storage;
        }
    }
}
