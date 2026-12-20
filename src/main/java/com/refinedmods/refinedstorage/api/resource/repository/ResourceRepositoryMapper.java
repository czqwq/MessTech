package com.refinedmods.refinedstorage.api.resource.repository;

import java.util.function.Function;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

@FunctionalInterface
public interface ResourceRepositoryMapper<T> extends Function<ResourceKey, T> {
}
