package com.refinedmods.refinedstorage.api.network.impl.node.task;

import java.util.List;

import com.refinedmods.refinedstorage.api.network.node.SchedulingMode;

public class RoundRobinSchedulingMode implements SchedulingMode {

    private final State state;

    public RoundRobinSchedulingMode(final State state) {
        this.state = state;
    }

    @Override
    public void execute(final List<? extends ScheduledTask> tasks) {
        final int size = tasks.size();
        if (size == 0) {
            state.setIndex(0);
            return;
        }
        // A missing resource must neither waste the rest of the tick nor give the next resource a second turn.
        final int start = Math.floorMod(state.getIndex(), size);
        int index = start;
        do {
            final boolean success = tasks.get(index)
                .run();
            if (++index == size) index = 0;
            if (tasks.size() != size) {
                // A transfer callback replaced the filters. Resume on the new list next tick.
                state.setIndex(0);
                return;
            }
            if (success) {
                state.setIndex(index);
                return;
            }
        } while (index != start);
        state.setIndex(start);
    }

    public int getIndex() {
        return state.getIndex();
    }

    public static class State {

        private final Runnable callback;
        private int index;

        public State(final Runnable callback, final int index) {
            this.index = index;
            this.callback = callback;
        }

        public int getIndex() {
            return index;
        }

        public void setIndex(final int index) {
            final boolean didChange = this.index != index;
            this.index = index;
            if (didChange) {
                callback.run();
            }
        }
    }
}
