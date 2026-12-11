package com.MessTech.common.ae;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import appeng.api.storage.data.IAEStack;

/** Snapshot differences must be computed before projecting either total into AE2's long change events. */
public final class AEInventoryChanges {

    private AEInventoryChanges() {}

    /** Null preserves AE2's original path when neither snapshot contains an overflowing aggregate. */
    public static <T extends IAEStack<T>> List<T> between(Iterable<T> before, Iterable<T> after) {
        Map<T, BigInteger> previous = snapshot(before);
        Map<T, BigInteger> current = snapshot(after);
        if (!hasLargeTotal(previous) && !hasLargeTotal(current)) return null;

        List<T> changes = new ArrayList<>();
        for (Map.Entry<T, BigInteger> entry : previous.entrySet()) {
            BigInteger amount = current.remove(entry.getKey());
            append(changes, entry.getKey(), (amount == null ? BigInteger.ZERO : amount).subtract(entry.getValue()));
        }
        for (Map.Entry<T, BigInteger> entry : current.entrySet()) {
            append(changes, entry.getKey(), entry.getValue());
        }
        return changes;
    }

    private static <T extends IAEStack<T>> Map<T, BigInteger> snapshot(Iterable<T> inventory) {
        Map<T, BigInteger> totals = new LinkedHashMap<>();
        // NetworkItemList can expose several contributions of the same resource rather than a combined record.
        for (T stack : inventory) totals.merge(stack, AELargeCount.exact(stack), BigInteger::add);
        return totals;
    }

    private static boolean hasLargeTotal(Map<?, BigInteger> totals) {
        for (BigInteger amount : totals.values()) {
            if (amount.compareTo(AELargeCount.LONG_MAX) > 0) return true;
        }
        return false;
    }

    private static <T extends IAEStack<T>> void append(List<T> changes, T prototype, BigInteger difference) {
        if (difference.signum() == 0) return;
        // Use a symmetric limit: consumers may negate a removal, so Long.MIN_VALUE must never be emitted.
        long magnitude = difference.abs()
            .min(AELargeCount.LONG_MAX)
            .longValueExact();
        T change = prototype.copy();
        change.setStackSize(difference.signum() < 0 ? -magnitude : magnitude);
        changes.add(change);
    }
}
