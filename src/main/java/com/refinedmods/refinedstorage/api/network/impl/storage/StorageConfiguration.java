package com.refinedmods.refinedstorage.api.network.impl.storage;

import java.util.Set;
import java.util.function.UnaryOperator;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.filter.FilterMode;
import com.refinedmods.refinedstorage.api.storage.AccessMode;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;

public interface StorageConfiguration extends PriorityProvider {

    AccessMode getAccessMode();

    boolean isVoidExcess();

    void setVoidExcess(boolean voidExcess);

    void setAccessMode(AccessMode accessMode);

    FilterMode getFilterMode();

    boolean isAllowed(ResourceKey resource);

    void setFilters(Set<ResourceKey> filters);

    void setNormalizer(UnaryOperator<ResourceKey> normalizer);

    void setFilterMode(FilterMode filterMode);

    void setInsertPriority(int insertPriority);

    void setExtractPriority(int extractPriority);

    boolean isActive();
}
