package com.refinedmods.refinedstorage.api.storage;

import java.util.Collection;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;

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
