package com.refinedmods.refinedstorage.api.network.node;

import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;

public interface StorageNetworkNodeDetailsProvider extends NetworkNodeDetailsProvider {

    @Nullable
    PriorityProvider getPriority();

    long getCapacity(Predicate<Storage> storageFilter);

    long getStored(Predicate<Storage> storageFilter);
}
