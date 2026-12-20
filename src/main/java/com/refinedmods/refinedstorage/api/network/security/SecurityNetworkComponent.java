package com.refinedmods.refinedstorage.api.network.security;

import com.refinedmods.refinedstorage.api.network.NetworkComponent;

public interface SecurityNetworkComponent extends NetworkComponent {

    boolean isAllowed(Permission permission, SecurityActor actor);

    boolean contains(SecurityNetworkComponent component);
}
