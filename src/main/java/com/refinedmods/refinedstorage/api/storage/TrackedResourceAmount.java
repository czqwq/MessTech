package com.refinedmods.refinedstorage.api.storage;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;

public record TrackedResourceAmount(ResourceAmount resourceAmount, @Nullable TrackedResource trackedResource) {}
