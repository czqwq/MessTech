package com.refinedmods.refinedstorage.api.network.node;

import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.network.NetworkComponent;
import com.refinedmods.refinedstorage.api.network.node.container.NetworkNodeContainer;

/**
 * Responsible for managing the connected network nodes in a network.
 */
public interface GraphNetworkComponent extends NetworkComponent {

    /**
     * @return all the containers currently present in this graph
     */
    Set<NetworkNodeContainer> getContainers();

    /**
     * Retrieves containers by container type.
     * It can be queried by exact class type or by interface type.
     *
     * @param clazz the container class type
     * @param <T>   the container class type
     * @return the containers matching the type
     */
    <T> Set<T> getContainers(Class<T> clazz);

    /**
     * Retrieves a container by key, defined in {@link NetworkNodeContainer#createKey()}.
     *
     * @param key the key
     * @return the container, or null if not found
     */
    @Nullable
    NetworkNodeContainer getContainer(Object key);

    void addListener(GraphListener listener);

    void removeListener(GraphListener listener);
}
