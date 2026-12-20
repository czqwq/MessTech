package com.refinedmods.refinedstorage.api.storage.tracked;

import java.util.Optional;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;

public interface TrackedStorageRepository {

    void update(ResourceKey resource, Actor actor, long time);

    Optional<TrackedResource> findTrackedResourceByActorType(ResourceKey resource, Class<? extends Actor> actorType);
}
