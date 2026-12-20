package com.MessTech.common.machine;

import java.util.function.ToIntFunction;

/** Item and fluid transactions both subtract their accepted amount from the live task stacks. */
final class NanoScaleOutput {

    private NanoScaleOutput() {}

    /** Commit any progress, even if another stack still has to wait. */
    static <T> boolean deliver(T[] stacks, ToIntFunction<T> amount, ToIntFunction<T> eject, Runnable commit) {
        boolean moved = false;
        boolean complete = true;
        for (T stack : stacks) {
            if (stack == null || amount.applyAsInt(stack) <= 0) continue;
            moved |= eject.applyAsInt(stack) > 0;
            complete &= amount.applyAsInt(stack) <= 0;
        }
        if (moved) commit.run();
        return complete;
    }
}
