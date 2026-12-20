package com.refinedmods.refinedstorage.api.storage.composite;

/**
 * Implement this on {@link com.refinedmods.refinedstorage.api.storage.Storage}s that have a priority that
 * are contained in an {@link CompositeStorage}.
 */
public interface PriorityProvider {

    /**
     * The priority, higher priority storages will be inserted into first.
     *
     * @return the priority
     */
    int getInsertPriority();

    /**
     * The priority, higher priority storages will be extracted from first.
     *
     * @return the priority
     */
    int getExtractPriority();
}
