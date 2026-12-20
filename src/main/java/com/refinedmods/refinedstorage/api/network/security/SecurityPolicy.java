package com.refinedmods.refinedstorage.api.network.security;

import java.util.Set;

public record SecurityPolicy(Set<Permission> allowedPermissions) {

    public static SecurityPolicy of(final Permission... permissions) {
        return new SecurityPolicy(Set.of(permissions));
    }

    public boolean isAllowed(final Permission permission) {
        return allowedPermissions.contains(permission);
    }
}
