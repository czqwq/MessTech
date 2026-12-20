package com.refinedmods.refinedstorage.api.resource;

import java.math.BigInteger;

import org.jetbrains.annotations.Nullable;

/**
 * Internal aggregate for the 1.7.10 port. Individual quantities and the network API use non-negative longs.
 * Combining multiple disks can exceed that range, so keep the exact total until removals bring it back in range.
 * Ordinary quantities never allocate a BigInteger.
 */
public class ResourceCount {

    private long value;
    @Nullable
    private BigInteger exact;

    public ResourceCount() {}

    protected ResourceCount(final ResourceCount source) {
        this.value = source.value;
        this.exact = source.exact;
    }

    public final long value() {
        return value;
    }

    /** Returns the visible change. Relays and Grid clients must never receive more than the displayed amount. */
    public final long add(final long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("Negative quantity");
        }
        final long space = Long.MAX_VALUE - value;
        if (amount <= space) {
            value += amount;
            return amount;
        }
        exact = (exact == null ? BigInteger.valueOf(value) : exact).add(BigInteger.valueOf(amount));
        value = Long.MAX_VALUE;
        return space;
    }

    /** Returns the visible decrease, which may be zero while the exact amount is still above the limit. */
    public final long remove(final long amount) {
        if (amount < 0 || amount > value) {
            throw new IllegalArgumentException("Invalid quantity to remove");
        }
        if (exact == null) {
            value -= amount;
            return amount;
        }
        exact = exact.subtract(BigInteger.valueOf(amount));
        if (exact.bitLength() > 63) {
            return 0;
        }
        value = exact.longValue();
        exact = null;
        return Long.MAX_VALUE - value;
    }

    public static long saturatedSum(final long left, final long right) {
        return right > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + right;
    }
}
