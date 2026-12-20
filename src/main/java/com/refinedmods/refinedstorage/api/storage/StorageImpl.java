package com.refinedmods.refinedstorage.api.storage;

import java.util.Collection;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;

/**
 * An implementation of a {@link Storage} which has a resource list as a backing list.
 */
public class StorageImpl implements Storage {

    private final MutableResourceList list;
    private final ResourceCount stored = new ResourceCount();

    public StorageImpl(final MutableResourceList list) {
        this.list = list;
        list.getAll()
            .forEach(key -> stored.add(list.get(key)));
    }

    public StorageImpl() {
        this(MutableResourceListImpl.create());
    }

    @Override
    public long extract(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        ResourceAmount.validate(resource, amount);
        final long availableAmount = list.get(resource);
        if (availableAmount == 0) {
            return 0;
        }
        final long maxExtract = Math.min(availableAmount, amount);
        return doExtract(resource, maxExtract, action);
    }

    private long doExtract(final ResourceKey resource, final long amount, final Action action) {
        if (action == Action.EXECUTE) {
            list.remove(resource, amount);
            stored.remove(amount);
        }
        return amount;
    }

    @Override
    public long insert(final ResourceKey resource, final long amount, final Action action, final Actor actor) {
        ResourceAmount.validate(resource, amount);
        // A single leaf must remain representable as one ResourceAmount when detached from a network.
        final long accepted = Math.min(amount, Long.MAX_VALUE - list.get(resource));
        if (accepted > 0 && action == Action.EXECUTE) {
            list.add(resource, accepted);
            stored.add(accepted);
        }
        return accepted;
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return list.copyState();
    }

    @Override
    public long getStored() {
        return stored.value();
    }
}
