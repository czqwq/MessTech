package com.refinedmods.refinedstorage.api.storage;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

import java.util.Collection;

/**
 * Represents a storage where the contents can be retrieved.
 */
public interface StorageView {
    /**
     * @return a list of resource amounts
     */
    Collection<ResourceAmount> getAll();

    /**
     * @return the amount stored
     */
    long getStored();
}
