package com.refinedmods.refinedstorage.api.network.security;

public enum SecurityDecision {
    /**
     * Allow the operation.
     */
    ALLOW,
    /**
     * Deny the operation.
     */
    DENY,
    /**
     * Pass the decision to the next {@link SecurityDecisionProvider}.
     */
    PASS
}
