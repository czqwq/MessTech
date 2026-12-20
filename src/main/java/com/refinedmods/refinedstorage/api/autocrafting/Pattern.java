package com.refinedmods.refinedstorage.api.autocrafting;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.refinedmods.refinedstorage.api.core.CoreValidations;

/**
 * Represents a unique pattern, with an ID.
 *
 * @param id     the id
 * @param layout the (non-unique) layout
 */
public record Pattern(UUID id, PatternLayout layout) {

    public Pattern {
        CoreValidations.validateNotNull(id, "ID cannot be null");
        CoreValidations.validateNotNull(layout, "Layout cannot be null");
    }

    @Override
    public boolean equals(@Nullable final Object obj) {
        return obj instanceof Pattern other && other.id()
            .equals(id)
            && other.layout()
                .equals(layout);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
