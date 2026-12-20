package com.refinedmods.refinedstorage.api.storage;

/**
 * Access mode of a storage.
 */
public enum AccessMode {

    /**
     * Insertions and extractions.
     */
    INSERT_EXTRACT,
    /**
     * Insert-only. Storage contents are still visible in the Grid.
     */
    INSERT,
    /**
     * Extract-only.
     */
    EXTRACT;

    public boolean isInsertOnly() {
        return this == INSERT;
    }

    public boolean isExtractOnly() {
        return this == EXTRACT;
    }
}
