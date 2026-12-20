package com.refinedmods.refinedstorage.api.storage;

/**
 * Represents an actor that can perform storage actions.
 */
@FunctionalInterface
public interface Actor {

    /**
     * An unidentified {@link Actor}.
     */
    Actor EMPTY = () -> "Empty";

    /**
     * @return the name of the actor
     */
    String getName();
}
