package com.colossalchest2.storage;

import java.util.Objects;
import java.util.Optional;

import net.minecraft.item.ItemStack;

/** One deep-storage item type and its long count. */
public final class DeepSlot {

    public static final DeepSlot EMPTY = new DeepSlot(null, 0, 0, false, false, null, null);
    private final ItemStack prototype, form;
    // Preserve the unit of a partial block across recipe changes and send it to viewers.
    private final CompressionFamily family;

    public Optional<CompressionFamily> family() {
        return Optional.ofNullable(family);
    }

    public DeepSlot withFamily(CompressionFamily value) {
        if (isEmpty() || value == family) return this;
        return new DeepSlot(prototype, count, remainder, locked, voiding, form, value);
    }

    private final long count, remainder;
    private final boolean locked, voiding;

    private DeepSlot(ItemStack prototype, long count, long remainder, boolean locked, boolean voiding, ItemStack form,
        CompressionFamily family) {
        this.prototype = prototype;
        this.count = count;
        this.remainder = remainder;
        this.locked = locked;
        this.voiding = voiding;
        this.form = form;
        this.family = family;
    }

    public static DeepSlot of(ItemStack p, long c, long r, boolean l, boolean v, ItemStack f) {
        return p == null || c == 0 && r == 0 && !l ? EMPTY
            : new DeepSlot(Stacks.one(p), c, r, l, v, Stacks.one(f), null);
    }

    public static DeepSlot of(ItemStack p, long c, boolean l, boolean v, ItemStack f) {
        return of(p, c, 0, l, v, f);
    }

    public static DeepSlot of(ItemStack p, long c, boolean l, ItemStack f) {
        return of(p, c, 0, l, false, f);
    }

    public static DeepSlot of(ItemStack p, long c) {
        return of(p, c, false, null);
    }

    public ItemStack getPrototype() {
        return prototype;
    }

    public long getCount() {
        return count;
    }

    public long getRemainder() {
        return remainder;
    }

    public boolean isLocked() {
        return locked;
    }

    public boolean isVoiding() {
        return voiding;
    }

    public Optional<ItemStack> getCompressionForm() {
        return Optional.ofNullable(form);
    }

    public boolean isEmpty() {
        return prototype == null;
    }

    public boolean matches(ItemStack item) {
        return !isEmpty() && Stacks.same(prototype, item);
    }

    public DeepSlot withCount(long n) {
        return of(prototype, n, remainder, locked, voiding, form).withFamily(family);
    }

    public DeepSlot withAmount(long n, long r) {
        return of(prototype, n, r, locked, voiding, form).withFamily(family);
    }

    public DeepSlot withContents(ItemStack p, long n, long r) {
        return of(p, n, r, locked, voiding, form);
    }

    public DeepSlot withVoiding(boolean v) {
        return of(prototype, count, remainder, locked, v, form).withFamily(family);
    }

    public DeepSlot withLocked(boolean l) {
        return of(prototype, count, remainder, l, voiding, form).withFamily(family);
    }

    public DeepSlot withCompressionForm(ItemStack f) {
        return of(prototype, count, remainder, locked, voiding, f).withFamily(family);
    }

    public boolean equals(Object o) {
        if (!(o instanceof DeepSlot s)) return false;
        return count == s.count && remainder == s.remainder
            && family == s.family
            && locked == s.locked
            && voiding == s.voiding
            && Stacks.same(form, s.form)
            && Stacks.same(prototype, s.prototype);
    }

    public int hashCode() {
        return Objects.hash(
            prototype == null ? null : prototype.getItem(),
            count,
            remainder,
            locked,
            voiding,
            form == null ? null : form.getItem());
    }
}
