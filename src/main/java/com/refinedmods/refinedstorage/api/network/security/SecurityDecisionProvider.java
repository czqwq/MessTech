package com.refinedmods.refinedstorage.api.network.security;

@FunctionalInterface
public interface SecurityDecisionProvider {

    SecurityDecision isAllowed(Permission permission, SecurityActor actor);

    default SecurityDecision isAllowed(final Permission permission) {
        return SecurityDecision.PASS;
    }

    default boolean isProviderActive() {
        return true;
    }

    default boolean contains(final SecurityNetworkComponent component) {
        return false;
    }
}
