package com.refinedmods.refinedstorage.legacy.security;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.refinedmods.refinedstorage.api.network.impl.node.security.SecurityDecisionProviderProxyNetworkNode;
import com.refinedmods.refinedstorage.api.network.impl.security.SecurityDecisionProviderImpl;
import com.refinedmods.refinedstorage.api.network.impl.security.SecurityNetworkComponentImpl;
import com.refinedmods.refinedstorage.api.network.security.Permission;
import com.refinedmods.refinedstorage.api.network.security.SecurityActor;
import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;

/** One RS security component per owner. Connecting a second owner's manager cannot grant access to the first. */
final class ManagerPolicies {

    private record Player(UUID id) implements SecurityActor {}

    private final Map<UUID, SecurityNetworkComponentImpl> managers = new HashMap<>();

    void add(UUID owner, Map<UUID, SecurityPolicy> cards, SecurityPolicy fallback) {
        SecurityDecisionProviderImpl policies = new SecurityDecisionProviderImpl();
        cards.forEach((id, policy) -> policies.setPolicy(new Player(id), policy));
        policies.setDefaultPolicy(fallback);
        // Never disable protection when a controller runs out of power.
        var provider = SecurityDecisionProviderProxyNetworkNode.activeSecurityDecisionProvider(policies);
        managers.computeIfAbsent(owner, ignored -> new SecurityNetworkComponentImpl(SecurityPolicy.of()))
            .onContainerAdded(() -> provider);
    }

    boolean allows(UUID id, Permission permission) {
        if (managers.isEmpty()) return true;
        if (id == null) return false;
        Player player = new Player(id);
        // The placer can edit their own manager, but network actions still require a matching or fallback card.
        for (SecurityNetworkComponentImpl component : managers.values()) {
            if (!component.isAllowed(permission, player)) return false;
        }
        return true;
    }
}
