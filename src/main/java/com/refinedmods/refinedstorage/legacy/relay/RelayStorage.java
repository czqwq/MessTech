package com.refinedmods.refinedstorage.legacy.relay;

import java.util.Collection;
import java.util.Collections;
import java.util.function.Predicate;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.core.component.ComponentMapFactory;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.NetworkComponent;
import com.refinedmods.refinedstorage.api.network.impl.NetworkImpl;
import com.refinedmods.refinedstorage.api.network.impl.node.relay.RelayComponentType;
import com.refinedmods.refinedstorage.api.network.impl.node.relay.RelayInputNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.node.relay.RelayOutputNetworkNode;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.filter.FilterMode;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.AccessMode;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.composite.CompositeAwareChild;
import com.refinedmods.refinedstorage.api.storage.composite.ParentComposite;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;

/** Mount the original relay pair. Its listener sends stock deltas to the output, including external changes. */
final class RelayStorage implements CompositeAwareChild, ParentComposite, PriorityProvider {

    @FunctionalInterface
    interface Permit {

        Permit ALWAYS = inserting -> true;

        boolean allows(boolean inserting);
    }

    record Route(StorageNetworkComponent input, RootStorage output, int insertPriority, int extractPriority,
        AccessMode access, Predicate<ResourceKey> visible, Permit permit) {

        Route(StorageNetworkComponent input, RootStorage output, int insertPriority, int extractPriority,
            AccessMode access, Predicate<ResourceKey> visible) {
            this(input, output, insertPriority, extractPriority, access, visible, Permit.ALWAYS);
        }
    }

    private enum Marker implements ResourceKey {
        BLOCKED
    }

    final Route route;
    private final RelayInputNetworkNode input = new RelayInputNetworkNode(0);
    private final CompositeAwareChild source;
    private final RelayRoutes routes;
    private final MutableResourceList contribution;
    private ParentComposite parent;

    RelayStorage(Route route) {
        this(route, new RelayRoutes(Collections.singletonList(route)));
    }

    RelayStorage(Route route, RelayRoutes routes) {
        this.route = route;
        this.routes = routes;
        contribution = routes.multiple(route) ? MutableResourceListImpl.create() : null;
        // The server already bills both sides of the relay as part of the network power pass.
        RelayOutputNetworkNode output = new RelayOutputNetworkNode(0);
        source = (CompositeAwareChild) output.getStorage();
        input.setOutputNode(output);
        input.setInsertPriority(route.insertPriority());
        input.setExtractPriority(route.extractPriority());
        input.setAccessMode(route.access());
        // The upstream filter uses normalized keys. A private sentinel lets the Forge predicate perform
        // comparison without ever dropping a metadata subtype or fluid tag from the actual resource.
        input.setFilterNormalizer(
            key -> key != Marker.BLOCKED && route.visible()
                .test(key) ? key : Marker.BLOCKED);
        input.setFilterMode(FilterMode.BLOCK);
        input.setFilters(Collections.singleton(Marker.BLOCKED));
        ComponentMapFactory<NetworkComponent, Network> components = new ComponentMapFactory<>();
        components.addFactory(StorageNetworkComponent.class, ignored -> route.input());
        input.setNetwork(new NetworkImpl(components));
        input.setComponentTypes(Collections.singleton(RelayComponentType.STORAGE));
        route.output()
            .addSource(this);
        routes.activate(this);
        input.setActive(true);
    }

    void detach() {
        if (parent == null) return;
        routes.deactivate(this);
        input.setNetwork(null);
        route.output()
            .removeSource(this);
    }

    @Override
    public void onAddedIntoComposite(ParentComposite composite) {
        parent = composite;
        source.onAddedIntoComposite(this);
    }

    @Override
    public void onRemovedFromComposite(ParentComposite composite) {
        source.onRemovedFromComposite(this);
        parent = null;
    }

    @Override
    public Amount compositeInsert(ResourceKey resource, long amount, Action action, Actor actor) {
        return routes.transfer(route, source, true, resource, amount, action, actor);
    }

    @Override
    public Amount compositeExtract(ResourceKey resource, long amount, Action action, Actor actor) {
        return routes.transfer(route, source, false, resource, amount, action, actor);
    }

    @Override
    public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
        return compositeInsert(resource, amount, action, actor).amount();
    }

    @Override
    public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
        return compositeExtract(resource, amount, action, actor).amount();
    }

    @Override
    public void onSourceAddedToChild(Storage storage) {
        for (ResourceAmount amount : storage.getAll()) addToCache(amount.resource(), amount.amount());
    }

    @Override
    public void onSourceRemovedFromChild(Storage storage) {
        for (ResourceAmount amount : storage.getAll()) removeFromCache(amount.resource(), amount.amount());
    }

    @Override
    public void addToCache(ResourceKey key, long amount) {
        routes.changed(this, key, amount);
    }

    @Override
    public void removeFromCache(ResourceKey key, long amount) {
        routes.changed(this, key, -amount);
    }

    void apply(ResourceKey key, long change) {
        if (change > 0) {
            if (contribution != null) contribution.add(key, change);
            parent.addToCache(key, change);
        } else if (change < 0) {
            if (contribution != null) {
                MutableResourceList.OperationResult result = contribution.remove(key, -change);
                if (result == null || result.change() == 0) return;
                change = result.change();
            }
            parent.removeFromCache(key, -change);
        }
    }

    long contributed(ResourceKey key) {
        if (contribution != null) return contribution.get(key);
        return route.visible()
            .test(key)
                ? route.input()
                    .get(key)
                : 0;
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return contribution == null ? source.getAll() : contribution.copyState();
    }

    @Override
    public long getStored() {
        if (contribution == null) return source.getStored();
        long total = 0;
        for (ResourceKey key : contribution.getAll()) {
            total = ResourceCount.saturatedSum(total, contribution.get(key));
        }
        return total;
    }

    @Override
    public int getInsertPriority() {
        return route.insertPriority();
    }

    @Override
    public int getExtractPriority() {
        return route.extractPriority();
    }
}
