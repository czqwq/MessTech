package com.refinedmods.refinedstorage.api.autocrafting.task;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;

public interface StepBehavior {
    StepBehavior DEFAULT = new StepBehavior() {
    };

    default boolean canStep(final Pattern pattern) {
        return true;
    }

    default int getSteps(final Pattern pattern) {
        return 1;
    }
}
