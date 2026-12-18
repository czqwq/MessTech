package com.appliedbotania.ae2;

import appeng.api.config.Actionable;

/** Network balances as seen by a Botania pool with an int-sized local buffer. */
public interface ManaPoolStorage {

    long insert(long amount, Actionable mode);

    long extract(long amount, Actionable mode);

    // A monitor can be locked between two queries without emitting an inventory change.
    default int poolBalance(int local) {
        long total = local + extract(Integer.MAX_VALUE - local, Actionable.SIMULATE);
        if (total <= Integer.MAX_VALUE / 2) return (int) total;
        return ManaNetworkAccess.visible(total, poolSpace(local));
    }

    default int poolSpace(int local) {
        return Integer.MAX_VALUE - local + (int) insert(local, Actionable.SIMULATE);
    }
}
