package com.refinedmods.refinedstorage.api.autocrafting.task;

import java.util.List;

import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;

/**
 * Provides access to the {@link ExternalPatternSink} for a {@link PatternLayout}.
 * Used in autocrafting tasks.
 */
@FunctionalInterface
public interface ExternalPatternSinkProvider {

    /**
     * @param patternLayout the pattern layout
     * @return a list of sinks for a pattern
     */
    List<ExternalPatternSink> getSinksByPatternLayout(PatternLayout patternLayout);
}
