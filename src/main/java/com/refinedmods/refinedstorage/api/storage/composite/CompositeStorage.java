package com.refinedmods.refinedstorage.api.storage.composite;

import java.util.List;

import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedStorage;

/**
 * This represents a single storage that can be backed by multiple storages.
 */
public interface CompositeStorage extends Storage, TrackedStorage {

    /**
     * Sorts storages that implement {@link PriorityProvider}.
     */
    void sortSources();

    /**
     * Adds a source and resorts them.
     *
     * @param source the source
     */
    void addSource(Storage source);

    /**
     * Removes a source and resorts them.
     *
     * @param source the source
     */
    void removeSource(Storage source);

    /**
     * @return an unmodifiable source list
     */
    List<Storage> getSources();

    /**
     * Clears all sources.
     */
    void clearSources();
}
