package com.refinedmods.refinedstorage.api.resource.repository;

import java.util.function.BiPredicate;

@FunctionalInterface
public interface ResourceRepositoryFilter<T> extends BiPredicate<ResourceRepository<T>, T> {
}
