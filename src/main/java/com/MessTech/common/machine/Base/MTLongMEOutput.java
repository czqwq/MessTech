package com.MessTech.common.machine.Base;

import appeng.api.storage.data.IAEStack;
import gregtech.common.tileentities.machines.outputme.base.MTEHatchOutputMEBase;

/** Long-count transfer used by the orbital pump and the TARDIS. The provider owns filtering and cache policy. */
public final class MTLongMEOutput {

    private MTLongMEOutput() {}

    public static <T extends IAEStack<T>> long insert(MTEHatchOutputMEBase<T> provider, T identity, long remaining) {
        // GT's normal mode can accept the entire tick's batch past nominal capacity. Its cache total is still a long.
        long amount = offer(
            remaining,
            provider.getCachedAmount(),
            provider.getCheckMode(),
            provider.getPhysicalSpace());
        if (amount <= 0) return 0;
        T stack = identity.copy()
            .setStackSize(amount);
        return provider.storePartial(stack, false) ? amount : 0;
    }

    static long offer(long remaining, long cached, boolean strict, long space) {
        if (remaining <= 0 || cached < 0) return 0;
        long safe = Math.min(remaining, Long.MAX_VALUE - cached);
        return strict ? Math.min(safe, Math.max(0, space)) : safe;
    }
}
