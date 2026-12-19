package com.MessTech.common.machine.steam;

import java.math.BigInteger;
import java.util.UUID;

/**
 * Server-side wireless steam transactions, in litres of ordinary steam. Callers pass the player UUID of the
 * machine owner every time, so joining or leaving a network takes effect even for already placed machines.
 * The overworld owns all mutable state, including in an integrated server that switches saves.
 */
public final class MTSteamNetworkRuntime {

    private MTSteamNetworkRuntime() {}

    /** The active network ID for HUD history. No network balance is created by a query. */
    public static UUID getDefaultNetwork(UUID owner) {
        if (owner == null) return null;
        MTSteamNetworkSavedData data = MTSteamNetworkSavedData.get();
        return data == null ? owner : data.networkOf(owner);
    }

    public static BigInteger getSteam(UUID owner) {
        if (owner == null) return BigInteger.ZERO;
        MTSteamNetworkSavedData data = MTSteamNetworkSavedData.get();
        return data == null ? BigInteger.ZERO : data.balance(owner);
    }

    /** All or nothing. Only consume steam from the uploading device once this returns true. */
    public static boolean addSteam(UUID owner, long litres) {
        if (owner == null || litres <= 0) return false;
        MTSteamNetworkSavedData data = MTSteamNetworkSavedData.get();
        return data != null && data.adjust(owner, BigInteger.valueOf(litres));
    }

    /** Return exactly what was debited, up to the requested amount. Pass only the tank's free capacity. */
    public static long drawSteam(UUID owner, long requested) {
        if (owner == null || requested <= 0) return 0L;
        MTSteamNetworkSavedData data = MTSteamNetworkSavedData.get();
        return data == null ? 0L : data.draw(owner, requested);
    }
}
