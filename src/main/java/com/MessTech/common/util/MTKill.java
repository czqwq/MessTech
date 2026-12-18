package com.MessTech.common.util;

/** The {@code /kill} branch of the shared true kill ladder. */
public final class MTKill extends MTKillBase {

    public static final MTKill INSTANCE = new MTKill();

    private MTKill() {
        super("Command", "death.attack.messtech.kill", "messtech.kill.failed");
    }
}
