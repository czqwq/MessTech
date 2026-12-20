package com.refinedmods.refinedstorage.api.network.node;

import java.util.List;

@FunctionalInterface
public interface SchedulingMode {

    void execute(List<? extends ScheduledTask> tasks);

    @FunctionalInterface
    interface ScheduledTask {

        boolean run();
    }
}
