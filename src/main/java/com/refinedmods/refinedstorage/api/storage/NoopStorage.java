package com.refinedmods.refinedstorage.api.storage;

import java.util.Collection;
import java.util.Collections;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

public class NoopStorage implements Storage {

    @Override
    public long extract(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        return 0;
    }

    @Override
    public long insert(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        return 0;
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return Collections.emptyList();
    }

    @Override
    public long getStored() {
        return 0;
    }
}
