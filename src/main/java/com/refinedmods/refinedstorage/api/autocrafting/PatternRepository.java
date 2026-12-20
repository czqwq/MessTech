package com.refinedmods.refinedstorage.api.autocrafting;

import com.refinedmods.refinedstorage.api.resource.ResourceKey;

import java.util.Collection;
import java.util.Set;

public interface PatternRepository {
    void add(Pattern pattern, int priority);

    void update(Pattern pattern, int priority);

    void remove(Pattern pattern);

    Collection<Pattern> getByOutput(ResourceKey output);

    Set<ResourceKey> getOutputs();

    Set<Pattern> getAll();
}
