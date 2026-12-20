package com.refinedmods.refinedstorage.api.network.node.exporter;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;

/**
 * A transfer strategy that transfers a resource from the network to a destination.
 */
@FunctionalInterface
public interface ExporterTransferStrategy {

    Result transfer(ResourceKey resource, Actor actor, Network network);

    enum Result {
        DESTINATION_DOES_NOT_ACCEPT,
        EXPORTED,
        SKIPPED,
        RESOURCE_MISSING,
        AUTOCRAFTING_STARTED,
        AUTOCRAFTING_MISSING_RESOURCES
    }
}
