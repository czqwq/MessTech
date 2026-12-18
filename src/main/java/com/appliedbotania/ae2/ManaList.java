package com.appliedbotania.ae2;

import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;

import appeng.api.config.FuzzyMode;
import appeng.api.storage.data.IItemList;

/** Retain the entry through resetStatus so AE can reuse its reference on a monitor refresh. */
final class ManaList implements IItemList<ManaStack> {

    private ManaStack entry;

    private ManaStack entry() {
        if (entry == null) entry = new ManaStack(0);
        return entry;
    }

    public void add(ManaStack stack) {
        if (stack != null) entry().add(stack);
    }

    public void addStorage(ManaStack stack) {
        if (stack != null) entry().incStackSize(stack.getStackSize());
    }

    public void addCrafting(ManaStack stack) {
        if (stack != null) entry().setCraftable(true);
    }

    public void addRequestable(ManaStack stack) {
        if (stack != null) {
            entry().incCountRequestable(stack.getCountRequestable());
            entry.setCountRequestableCrafts(entry.getCountRequestableCrafts() + stack.getCountRequestableCrafts());
        }
    }

    public ManaStack findPrecise(ManaStack stack) {
        return stack == null ? null : entry;
    }

    public ManaStack getFirstItem() {
        return isEmpty() ? null : entry;
    }

    public boolean isEmpty() {
        return entry == null || !entry.isMeaningful();
    }

    public int size() {
        return isEmpty() ? 0 : 1;
    }

    public void resetStatus() {
        if (entry != null) entry.reset();
    }

    public ManaStorageChannel getStackType() {
        return ManaStorageChannel.INSTANCE;
    }

    public Collection<ManaStack> findFuzzy(ManaStack filter, FuzzyMode mode) {
        return isEmpty() ? Collections.emptyList() : Collections.singletonList(entry);
    }

    public Iterator<ManaStack> iterator() {
        return findFuzzy(entry, FuzzyMode.IGNORE_ALL).iterator();
    }
}
