package com.MessTech.common.machine.omega;

import gregtech.api.enums.TickTime;

/** Interpret GT's progress counter directly. A worker recipe check must never advance or restart the ring. */
public enum OmegaCycle {

    IDLE,
    START,
    RUNNING,
    LAST_TICK;

    public static OmegaCycle at(int elapsed, int duration) {
        if (duration != TickTime.SECOND || elapsed < 0 || elapsed >= duration) return IDLE;
        if (elapsed == 0) return START;
        return elapsed == duration - 1 ? LAST_TICK : RUNNING;
    }

    /** GT itself checks recipes at startup and when it resets the counter at the end of a cycle. */
    public boolean allowsWorkerCheck() {
        return this == RUNNING || this == LAST_TICK;
    }

    public boolean startsRing(boolean wasRunning, boolean hasBeam) {
        return this == START && !wasRunning && hasBeam;
    }
}
