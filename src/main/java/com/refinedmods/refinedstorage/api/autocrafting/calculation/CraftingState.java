package com.refinedmods.refinedstorage.api.autocrafting.calculation;

import java.util.HashMap;
import java.util.Map;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.LazyCopyMutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;

class CraftingState {

    private final MutableResourceList storage;
    private final MutableResourceList internalStorage;
    private final Map<ResourceKey, Long> plannedAmounts;

    private CraftingState(final MutableResourceList storage, final MutableResourceList internalStorage,
        final Map<ResourceKey, Long> plannedAmounts) {
        this.storage = storage;
        this.internalStorage = internalStorage;
        this.plannedAmounts = plannedAmounts;
    }

    void extractFromInternalStorage(final ResourceKey resource, final long amount) {
        internalStorage.remove(resource, amount);
    }

    void extractFromStorage(final ResourceKey resource, final long amount) {
        plannedAmounts.merge(resource, amount, Math::addExact);
        storage.remove(resource, amount);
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
        return new CraftingState(storage.copy(), internalStorage.copy(), new HashMap<>(plannedAmounts));
    }

    static CraftingState of(final RootStorage rootStorage) {
        final MutableResourceListImpl storage = MutableResourceListImpl.create();
        rootStorage.getAll()
            .forEach(storage::add);
        return new CraftingState(
            LazyCopyMutableResourceList.create(storage),
            MutableResourceListImpl.create(),
            new HashMap<>());
    }

    ResourceState getResource(final ResourceKey resource) {
        return new ResourceState(resource, storage.get(resource), internalStorage.get(resource));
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
