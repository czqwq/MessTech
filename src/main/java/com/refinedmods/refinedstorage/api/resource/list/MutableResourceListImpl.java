package com.refinedmods.refinedstorage.api.resource.list;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

/**
 * An implementation of a {@link ResourceList} that stores the resource entries in memory.
 */
public class MutableResourceListImpl implements MutableResourceList {

    private final Map<ResourceKey, Entry> entries;

    private MutableResourceListImpl(final Map<ResourceKey, Entry> entries) {
        this.entries = entries;
    }

    public static MutableResourceListImpl create() {
        return new MutableResourceListImpl(new HashMap<>());
    }

    private static MutableResourceListImpl createCopy(final Map<ResourceKey, Entry> entries) {
        final Map<ResourceKey, Entry> newEntries = entries instanceof LinkedHashMap<?, ?>
            ? new LinkedHashMap<>(entries.size())
            : new HashMap<>(entries.size());
        entries.forEach((key, entry) -> newEntries.put(key, new Entry(entry)));
        return new MutableResourceListImpl(newEntries);
    }

    public static MutableResourceListImpl orderPreserving() {
        return new MutableResourceListImpl(new LinkedHashMap<>());
    }

    @Override
    public OperationResult add(final ResourceKey resource, final long amount) {
        ResourceAmount.validate(resource, amount);
        final Entry existing = entries.get(resource);
        if (existing != null) {
            return addToExisting(existing, amount);
        } else {
            return addNew(resource, amount);
        }
    }

    private OperationResult addToExisting(final Entry entry, final long amount) {
        final long visible = entry.add(amount);
        return new OperationResult(entry.resource, entry.value(), visible, true);
    }

    private OperationResult addNew(final ResourceKey resource, final long amount) {
        final Entry entry = new Entry(resource, amount);
        entries.put(resource, entry);
        return new OperationResult(resource, amount, amount, true);
    }

    @Override
    @Nullable
    public OperationResult remove(final ResourceKey resource, final long amount) {
        ResourceAmount.validate(resource, amount);
        final Entry existing = entries.get(resource);
        if (existing == null) {
            return null;
        }
        final long visible = existing.remove(Math.min(amount, existing.value()));
        final boolean available = existing.value() != 0;
        if (!available) {
            entries.remove(resource);
        }
        return new OperationResult(existing.resource, existing.value(), -visible, available);
    }

    @Override
    public Collection<ResourceAmount> copyState() {
        return entries.values()
            .stream()
            .map(Entry::toResourceAmount)
            .toList();
    }

    @Override
    public Set<ResourceKey> getAll() {
        return entries.keySet();
    }

    @Override
    public long get(final ResourceKey resource) {
        final Entry entry = entries.get(resource);
        return entry != null ? entry.value() : 0;
    }

    @Override
    public boolean contains(final ResourceKey resource) {
        return entries.containsKey(resource);
    }

    @Override
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    @Override
    public void clear() {
        entries.clear();
    }

    @Override
    public MutableResourceList copy() {
        return MutableResourceListImpl.createCopy(entries);
    }

    @Override
    public String toString() {
        return entries.toString();
    }

    private static final class Entry extends ResourceCount {

        private final ResourceKey resource;

        private Entry(final ResourceKey resource, final long amount) {
            this.resource = resource;
            add(amount);
        }

        private Entry(final Entry source) {
            super(source);
            this.resource = source.resource;
        }

        private ResourceAmount toResourceAmount() {
            return new ResourceAmount(resource, value());
        }

        @Override
        public String toString() {
            return String.valueOf(value());
        }
    }
}
