package com.refinedmods.refinedstorage.api.storage;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;

import org.jetbrains.annotations.Nullable;

public record TrackedResourceAmount(ResourceAmount resourceAmount, @Nullable TrackedResource trackedResource) {
}
