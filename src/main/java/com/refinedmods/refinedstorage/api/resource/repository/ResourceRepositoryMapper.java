package com.refinedmods.refinedstorage.api.resource.repository;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

import java.util.function.Function;

@FunctionalInterface
public interface ResourceRepositoryMapper<T> extends Function<ResourceKey, T> {
}
