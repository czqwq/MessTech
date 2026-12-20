package com.refinedmods.refinedstorage.api.storage;

/**
 * The storage state can be cached and obtained by {@link StateTrackedStorage}.
 */
public enum StorageState {
    /**
     * There is no storage in the container.
     */
    NONE,
    /**
     * There is a storage present in the container, but the container is inactive.
     */
    INACTIVE,
    /**
     * The storage is active and has enough capacity to store more resources.
     */
    NORMAL,
    /**
     * The storage is active and has less than 25% capacity left.
     */
    NEAR_CAPACITY,
    /**
     * The storage is active and full.
     */
    FULL
}
