package com.refinedmods.refinedstorage.api.network.node.grid;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.ExtractableStorage;
import com.refinedmods.refinedstorage.api.storage.InsertableStorage;

/**
 * Grid operations, used for grids to interact with the storage network.
 */
public interface GridOperations {

    /**
     * Tries to move a resource from the network storage to the destination.
     * The amount being extracted depends on the extraction mode.
     *
     * @param resource    the resource
     * @param extractMode the extract mode
     * @param destination the destination
     */
    boolean extract(ResourceKey resource, GridExtractMode extractMode, InsertableStorage destination);

    /**
     * Tries to move a resource from the source to the network storage.
     * The amount being inserted depends on the insert mode.
     *
     * @param resource   the resource
     * @param insertMode the insertion mode
     * @param source     the source
     */
    boolean insert(ResourceKey resource, GridInsertMode insertMode, ExtractableStorage source);
}
