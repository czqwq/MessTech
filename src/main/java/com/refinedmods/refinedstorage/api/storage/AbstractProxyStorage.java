package com.refinedmods.refinedstorage.api.storage;

import java.util.Collection;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.core.CoreValidations;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

/**
 * This is a utility class to easily decorate a {@link Storage}.
 */
public abstract class AbstractProxyStorage implements Storage {

    protected final Storage delegate;

    /**
     * @param delegate the storage to delegate operations to, may not be null
     */
    protected AbstractProxyStorage(final Storage delegate) {
        CoreValidations.validateNotNull(delegate, "Delegate must not be null");
        this.delegate = delegate;
    }

    @Override
    public long extract(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        return delegate.extract(resource, amount, action, actor);
    }

    @Override
    public long insert(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        return delegate.insert(resource, amount, action, actor);
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return delegate.getAll();
    }

    @Override
    public long getStored() {
        return delegate.getStored();
    }
}
