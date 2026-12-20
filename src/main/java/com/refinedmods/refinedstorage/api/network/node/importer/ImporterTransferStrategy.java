package com.refinedmods.refinedstorage.api.network.node.importer;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.resource.filter.Filter;
import com.refinedmods.refinedstorage.api.storage.Actor;

/**
 * An importer transfer strategy transfers resources from a source to the network.
 */
public interface ImporterTransferStrategy {

    boolean transfer(Filter filter, Actor actor, Network network);
}
