package com.refinedmods.refinedstorage.api.network.node.grid;

public enum GridExtractMode {
    /**
     * Will try to extract the entire resource, depending on the maximum count of said resource.
     */
    ENTIRE_RESOURCE,
    /**
     * Will try to extract half of an entire resource, depending on the maximum count of said resource.
     */
    HALF_RESOURCE,
    /**
     * Will try to extract a single resource.
     */
    SINGLE_RESOURCE
}
