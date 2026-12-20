package com.refinedmods.refinedstorage.api.storage.tracked;

import java.util.Optional;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;

/**
 * A storage that is able to track resources being modified.
 */
public interface TrackedStorage extends Storage {

    /**
     * Finds the tracked resource by actor type.
     *
     * @param resource  the resource
     * @param actorType the actor type
     * @return the tracked resource modified by the given actor type, if present
     */
    Optional<TrackedResource> findTrackedResourceByActorType(ResourceKey resource, Class<? extends Actor> actorType);
}
