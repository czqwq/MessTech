package com.MessTech.common.machine.AIC.assembly;

import java.util.ArrayList;
import java.util.List;

import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEStack;

/** Tracks the actual network withdrawals made while GT commits an AIC input group. */
public final class AssemblyMETransaction implements AutoCloseable {

    private static final ThreadLocal<AssemblyMETransaction> ACTIVE = new ThreadLocal<>();
    private final List<Runnable> refunds = new ArrayList<>();
    private final AssemblyResources remainder = new AssemblyResources();

    public AssemblyMETransaction() {
        if (ACTIVE.get() != null) throw new IllegalStateException("Nested AIC input transaction");
        ACTIVE.set(this);
    }

    public static <T extends IAEStack<T>> void record(IMEInventory<T> inventory, T extracted, BaseActionSource source) {
        AssemblyMETransaction transaction = ACTIVE.get();
        if (transaction == null || extracted == null || extracted.getStackSize() <= 0) return;
        T refund = extracted.copy();
        transaction.refunds.add(() -> {
            T left = refund;
            try {
                left = inventory.injectItems(refund, Actionable.MODULATE, source);
            } catch (RuntimeException unavailable) {
                // Keep withdrawals that cannot be returned in the controller's saved output buffer.
            }
            if (left != null) transaction.remainder.add(left, left.getStackSize());
        });
    }

    public AssemblyResources rollback() {
        for (Runnable refund : refunds) refund.run();
        refunds.clear();
        return remainder;
    }

    @Override
    public void close() {
        ACTIVE.remove();
    }
}
