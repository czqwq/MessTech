package com.refinedmods.refinedstorage.api.storage;

/**
 * Represents a storage that can be inserted into, extracted and read from.
 */
public interface Storage extends StorageView, InsertableStorage, ExtractableStorage {
}
