package com.refinedmods.refinedstorage.api.storage;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

/**
 * Represents a storage that can be extracted from.
 */
public interface ExtractableStorage {

    /**
     * Extracts a resource from a storage.
     *
     * @param resource the resource, may not be null
     * @param amount   the amount, must be larger than 0
     * @param action   the mode of extraction
     * @param actor    the source
     * @return the amount extracted
     */
    long extract(ResourceKey resource, long amount, Action action, Actor actor);
}
