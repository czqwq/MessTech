package com.colossalchest2.storage;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.item.ItemStack;

import com.colossalchest2.api.IChestContents;
import com.google.common.collect.Lists;

/**
 * Deep-slot storage engine: a fixed number of slots, each holding one item type with a long count.
 * Capacity is determined by a {@link CapacityProfile}.
 * Slots holding more than their capacity are extract-only.
 * This ensures that lowering capacity never deletes items.
 *
 * @author rubensworks
 */
public class ChestStorage implements IChestContents {

    private DeepSlot[] slots;
    private CapacityProfile profile;
    private int slotLimit = Integer.MAX_VALUE;
    private final BitSet dirty = new BitSet();
    private final List<IntConsumer> listeners = Lists.newArrayList();
    private int state;
    private Supplier<CompressionFamilies> compression;
    private Predicate<ItemStack> insertFilter = type -> true;

    public ChestStorage(int slotCount, CapacityProfile profile) {
        if (slotCount < 0) {
            throw new IllegalArgumentException("Negative slot count: " + slotCount);
        }
        this.slots = new DeepSlot[slotCount];
        Arrays.fill(this.slots, DeepSlot.EMPTY);
        this.profile = profile;
    }

    @Override
    public int getSlotCount() {
        return slots.length;
    }

    @Override
    public ItemStack getSlotType(int slot) {
        return getSlot(slot).getPrototype();
    }

    @Override
    public long getSlotAmount(int slot) {
        return getSlot(slot).getCount();
    }

    public CapacityProfile getProfile() {
        return profile;
    }

    public DeepSlot getSlot(int slot) {
        return slots[slot];
    }

    /**
     * @return A value that changes whenever the contents or capacities change.
     */
    public int getState() {
        return state;
    }

    /**
     * @param insertFilter Which item types may be inserted, on top of the other rules.
     */
    public void setInsertFilter(Predicate<ItemStack> insertFilter) {
        this.insertFilter = insertFilter;
    }

    /**
     * Turn compression on or off. Turning it on converts slots holding a smaller form of a family into its largest
     * form, keeping what does not make a whole item as remainder.
     *
     * @param compression The families to compress, or null to stop compressing.
     */
    public void setCompression(Supplier<CompressionFamilies> compression) {
        this.compression = compression;
        for (int slot = 0; slot < slots.length; slot++) {
            DeepSlot current = slots[slot];
            if (current.isEmpty()) continue;
            CompressionFamily family = getFamily(current.getPrototype()).orElse(null);
            if (current.getRemainder() > 0 && current.family()
                .isPresent()
                && !current.family()
                    .get()
                    .equivalent(family))
                continue;
            if (family == null) {
                setSlot(
                    slot,
                    current.withCompressionForm(null)
                        .withFamily(null));
                continue;
            }
            int index = family.indexOf(current.getPrototype());
            if (index < 0 || index > 0 && current.getRemainder() > 0) continue;
            if (index > 0) {
                long base = family.toBaseUnits(index, current.getCount());
                current = current
                    .withContents(family.get(0), family.fromBaseUnits(0, base), family.remainderBaseUnits(0, base));
            }
            if (family.indexOf(
                current.getCompressionForm()
                    .orElse(null))
                < 0) current = current.withCompressionForm(null);
            setSlot(slot, current.withFamily(family));
        }
    }

    public Optional<CompressionFamily> slotFamily(int slot) {
        return isCompressing() ? slots[slot].family() : Optional.empty();
    }

    private boolean changedFamily(DeepSlot slot) {
        return slot.family()
            .isPresent()
                ? !slot.family()
                    .get()
                    .equivalent(getFamily(slot.getPrototype()).orElse(null))
                : slot.getRemainder() != 0;
    }

    public double fillRatio(int slot) {
        DeepSlot value = slots[slot];
        long capacity = getCapacity(slot);
        if (capacity <= 0) return 1;
        double units = value.family()
            .map(f -> (double) f.units(0))
            .orElse(1D);
        return Math.min(1, (value.getCount() + value.getRemainder() / units) / capacity);
    }

    public void setSlotLimit(int limit) {
        if (slotLimit != limit) {
            slotLimit = limit;
            changed(-1);
        }
    }

    public boolean isCompressing() {
        return compression != null;
    }

    /**
     * @param type An item type.
     * @return Its compression family, if compression is on.
     */
    public Optional<CompressionFamily> getFamily(ItemStack type) {
        return compression == null ? Optional.empty()
            : compression.get()
                .find(type);
    }

    /**
     * @param type An item type.
     * @return The type a slot holds it as: the largest form of its family while compressing, else the type itself.
     */
    public ItemStack getStoredType(ItemStack type) {
        return getFamily(type).map(family -> family.get(0))
            .orElse(type);
    }

    /**
     * @param type An item type.
     * @return The capacity of any slot for the given type, in items of that type.
     */
    public long getCapacity(ItemStack type) {
        Optional<CompressionFamily> family = getFamily(type);
        if (family.isPresent()) {
            CompressionFamily f = family.get();
            long baseUnits = CapacityProfile.saturatedMultiply(
                profile.capacityFor(
                    f.get(0)
                        .getMaxStackSize()),
                f.units(0));
            return f.fromBaseUnits(f.indexOf(type), baseUnits);
        }
        return profile.capacityFor(type.getMaxStackSize());
    }

    /**
     * @param slot A slot index.
     * @return The type extraction from the slot gives: for a compressed slot its chosen form, else its type.
     */
    public ItemStack getExtractionType(int slot) {
        DeepSlot deepSlot = slots[slot];
        Optional<CompressionFamily> family = slotFamily(slot);
        if (family.isPresent() && deepSlot.getCompressionForm()
            .map(
                form -> family.get()
                    .indexOf(form) >= 0)
            .orElse(false)) {
            return deepSlot.getCompressionForm()
                .get();
        }
        return deepSlot.getPrototype();
    }

    /**
     * @param slot A slot index.
     * @param type A type the slot's contents can be extracted in.
     * @return How many whole items of the type the slot holds.
     */
    public long getAvailable(int slot, ItemStack type) {
        DeepSlot deepSlot = slots[slot];
        Optional<CompressionFamily> family = slotFamily(slot);
        if (family.isPresent() && family.get()
            .indexOf(type) >= 0) {
            CompressionFamily f = family.get();
            return f.fromBaseUnits(f.indexOf(type), getBaseUnits(deepSlot, f));
        }
        return deepSlot.matches(type) ? deepSlot.getCount() : 0;
    }

    private static long getBaseUnits(DeepSlot deepSlot, CompressionFamily family) {
        return CapacityProfile.saturatedAdd(family.toBaseUnits(0, deepSlot.getCount()), deepSlot.getRemainder());
    }

    /**
     * @param slot A slot index.
     * @return The capacity of the slot for its current type, or for a full-stack type if empty.
     */
    public long getCapacity(int slot) {
        DeepSlot deepSlot = slots[slot];
        return profile.capacityFor(
            deepSlot.isEmpty() ? 64
                : deepSlot.getPrototype()
                    .getMaxStackSize());
    }

    /** Test the slot's saved conversion chain, including extract-only families from older recipes. */
    public boolean holdsForm(int slot, ItemStack type) {
        return slots[slot].matches(type) || slotFamily(slot).map(f -> f.indexOf(type) >= 0)
            .orElse(false);
    }

    public long capacityInForm(int slot, ItemStack type) {
        CompressionFamily f = slotFamily(slot).orElse(null);
        if (f != null && f.indexOf(type) >= 0)
            return f.fromBaseUnits(f.indexOf(type), f.toBaseUnits(0, getCapacity(slot)));
        return slots[slot].matches(type) ? getCapacity(slot) : 0;
    }

    /**
     * @param slot A slot index.
     * @return If the slot holds more than its capacity, so it only allows extraction.
     */
    public boolean isExtractOnly(int slot) {
        DeepSlot deepSlot = slots[slot];
        return slot >= slotLimit
            || !deepSlot.isEmpty() && (changedFamily(deepSlot) || exceeds(deepSlot, getCapacity(slot)));
    }

    /**
     * @param slot A slot index.
     * @param type An item type.
     * @return If the type may go into the slot, ignoring how full it is.
     */
    public boolean canAccept(int slot, ItemStack type) {
        if (slot >= slotLimit || type == null
            || getCapacity(type) <= 0
            || !Stacks.canStore(type)
            || !insertFilter.test(type)) {
            return false;
        }
        DeepSlot deepSlot = slots[slot];
        return deepSlot.isEmpty() || !changedFamily(deepSlot) && deepSlot.matches(getStoredType(type));
    }

    private static boolean exceeds(DeepSlot slot, long limit) {
        return slot.getCount() > limit || (slot.getCount() == limit && slot.getRemainder() > 0);
    }

    public boolean canFit(ItemStack type) {
        return insert(type, 1, true) == 1;
    }

    /**
     * Insert into a specific slot.
     *
     * @param slot     A slot index.
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @return The amount that was (or would be) inserted.
     */
    public long insert(int slot, ItemStack type, long amount, boolean simulate) {
        if (amount <= 0 || !canAccept(slot, type)) {
            return 0;
        }
        DeepSlot deepSlot = slots[slot];
        Optional<CompressionFamily> family = getFamily(type);
        if (family.isPresent()) {
            // Counted in base units, stored as whole items of the largest form plus a remainder.
            CompressionFamily f = family.get();
            int form = f.indexOf(type);
            long current = deepSlot.isEmpty() ? 0 : getBaseUnits(deepSlot, f);
            long capacity = f.toBaseUnits(form, getCapacity(type));
            long inserted = Math.min(amount, Math.max(0, capacity - current) / f.units(form));
            if (!simulate && inserted > 0) {
                long base = current + f.toBaseUnits(form, inserted);
                ItemStack largest = f.get(0);
                long count = f.fromBaseUnits(0, base);
                long remainder = f.remainderBaseUnits(0, base);
                setSlot(
                    slot,
                    deepSlot.isEmpty() ? DeepSlot.of(largest, count, remainder, false, false, null)
                        .withFamily(f)
                        : deepSlot.withContents(largest, count, remainder)
                            .withFamily(f));
            }
            return inserted;
        }
        long space = Math.max(0, getCapacity(type) - deepSlot.getCount());
        long inserted = Math.min(amount, space);
        if (!simulate && inserted > 0) {
            setSlot(
                slot,
                deepSlot.isEmpty() ? DeepSlot.of(type, inserted) : deepSlot.withCount(deepSlot.getCount() + inserted));
        }
        return inserted;
    }

    /**
     * Insert anywhere: first into slots of the same type, then into free unlocked slots.
     *
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @return The amount that was (or would be) inserted.
     */
    public long insert(ItemStack type, long amount, boolean simulate) {
        long remaining = amount;
        ItemStack stored = getStoredType(type);
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            if (slots[slot].matches(stored)) {
                remaining -= insert(slot, type, remaining, simulate);
            }
        }
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            if (slots[slot].isEmpty()) {
                remaining -= insert(slot, type, remaining, simulate);
            }
        }
        return amount - remaining;
    }

    /**
     * Extract from a specific slot in its {@link #getExtractionType(int)}, also from extract-only slots.
     *
     * @param slot     A slot index.
     * @param amount   The maximum amount to extract.
     * @param simulate If the storage must not change.
     * @return The amount that was (or would be) extracted.
     */
    public long extract(int slot, long amount, boolean simulate) {
        return extract(slot, getExtractionType(slot), amount, simulate);
    }

    /**
     * Extract from a specific slot in a given type, which for a compressed slot can be any form of its family.
     *
     * @param slot     A slot index.
     * @param type     The type to extract in.
     * @param amount   The maximum amount to extract.
     * @param simulate If the storage must not change.
     * @return The amount that was (or would be) extracted, in items of the type.
     */
    public long extract(int slot, ItemStack type, long amount, boolean simulate) {
        DeepSlot deepSlot = slots[slot];
        long extracted = Math.min(Math.max(0, amount), getAvailable(slot, type));
        if (!simulate && extracted > 0) {
            Optional<CompressionFamily> family = slotFamily(slot);
            if (family.isPresent() && family.get()
                .indexOf(type) >= 0) {
                CompressionFamily f = family.get();
                long base = getBaseUnits(deepSlot, f) - f.toBaseUnits(f.indexOf(type), extracted);
                DeepSlot result = deepSlot.withAmount(f.fromBaseUnits(0, base), f.remainderBaseUnits(0, base));
                if (base == 0 && result.isLocked() && changedFamily(result)) result = result.withCompressionForm(null)
                    .withFamily(null);
                setSlot(slot, result);
            } else {
                setSlot(slot, deepSlot.withCount(deepSlot.getCount() - extracted));
            }
        }
        return extracted;
    }

    /**
     * Extract a type from any slot holding it.
     *
     * @param type     The item type.
     * @param amount   The maximum amount to extract.
     * @param simulate If the storage must not change.
     * @return The amount that was (or would be) extracted.
     */
    public long extract(ItemStack type, long amount, boolean simulate) {
        long remaining = amount;
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            remaining -= extract(slot, type, remaining, simulate);
        }
        return amount - remaining;
    }

    /**
     * Lock or unlock a slot. Empty slots without a type cannot be locked.
     *
     * @param slot   A slot index.
     * @param locked The new lock state.
     * @return If the slot now has the requested lock state.
     */
    public boolean setLocked(int slot, boolean locked) {
        DeepSlot deepSlot = slots[slot];
        if (deepSlot.isEmpty()) {
            return !locked;
        }
        if (deepSlot.isLocked() != locked) {
            setSlot(slot, deepSlot.withLocked(locked));
        }
        return true;
    }

    /**
     * Reserve an empty slot for a type at zero count, or lock a slot already holding that type.
     *
     * @param slot A slot index.
     * @param type The item type to reserve.
     * @return If the slot was locked to the type.
     */
    public boolean lockTo(int slot, ItemStack type) {
        DeepSlot deepSlot = slots[slot];
        if (slot >= slotLimit || type == null || !Stacks.canStore(type)) {
            return false;
        }
        type = getStoredType(type);
        if (deepSlot.matches(type)) {
            return setLocked(slot, true);
        }
        if (deepSlot.getCount() > 0 || deepSlot.getRemainder() > 0) {
            return false;
        }
        setSlot(
            slot,
            DeepSlot.of(type, 0, true, null)
                .withFamily(getFamily(type).orElse(null)));
        return true;
    }

    /**
     * Lock all slots that hold items.
     *
     * @return The number of newly locked slots.
     */
    public int lockAllFilled() {
        int count = 0;
        for (int slot = 0; slot < slots.length; slot++) {
            if (!slots[slot].isEmpty() && !slots[slot].isLocked()) {
                setLocked(slot, true);
                count++;
            }
        }
        return count;
    }

    /**
     * Unlock all slots. Contents are untouched, empty reserved slots become free.
     */
    public void clearLocks() {
        for (int slot = 0; slot < slots.length; slot++) {
            if (slots[slot].isLocked()) {
                setLocked(slot, false);
            }
        }
    }

    /**
     * Mark or unmark a slot as voiding. Empty slots without a type cannot be marked.
     *
     * @param slot    A slot index.
     * @param voiding The new state.
     * @return If the slot now has the requested state.
     */
    public boolean setVoiding(int slot, boolean voiding) {
        DeepSlot deepSlot = slots[slot];
        if (deepSlot.isEmpty()) {
            return !voiding;
        }
        if (deepSlot.isVoiding() != voiding) {
            setSlot(slot, deepSlot.withVoiding(voiding));
        }
        return true;
    }

    /**
     * Mark all slots that hold items as voiding.
     *
     * @return The number of newly marked slots.
     */
    public int voidAllFilled() {
        int count = 0;
        for (int slot = 0; slot < slots.length; slot++) {
            if (!slots[slot].isEmpty() && !slots[slot].isVoiding()) {
                setVoiding(slot, true);
                count++;
            }
        }
        return count;
    }

    /**
     * Unmark all voiding slots.
     */
    public void clearVoids() {
        for (int slot = 0; slot < slots.length; slot++) {
            if (slots[slot].isVoiding()) {
                setVoiding(slot, false);
            }
        }
    }

    /**
     * @param type An item type.
     * @return If a voiding slot holds the type.
     */
    public boolean isVoided(ItemStack type) {
        ItemStack stored = getStoredType(type);
        for (int i = 0; i < slots.length && i < slotLimit; i++) {
            DeepSlot deepSlot = slots[i];
            if (deepSlot.isVoiding() && deepSlot.matches(stored) && !changedFamily(deepSlot)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Insert from automation. A type held by a voiding slot only fills the slots that already hold it, and what does
     * not fit is destroyed, so voided overflow never takes new slots. Player inserts never void.
     *
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @return The amount accepted, including what is destroyed.
     */
    public long insertAutomated(ItemStack type, long amount, boolean simulate) {
        return insertAutomated(type, amount, simulate, false);
    }

    /**
     * {@link #insertAutomated(ItemStack, long, boolean)}, optionally voiding like every slot is voiding.
     *
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @param voidFull If any held type is voided, as through a Void wall.
     * @return The amount accepted, including what is destroyed.
     */
    public long insertAutomated(ItemStack type, long amount, boolean simulate, boolean voidFull) {
        if (amount <= 0 || !Stacks.canStore(type) || !insertFilter.test(type)) return 0;
        if (!isVoided(type) && !(voidFull && holds(type))) {
            return insert(type, amount, simulate);
        }
        insertIntoSlotsHolding(type, amount, simulate);
        return amount;
    }

    /**
     * Insert from automation into a specific slot. What does not fit is destroyed if the slot is voiding for the type
     * and no other slot holding the type has room, so automation walking the slots does not void what fits elsewhere.
     *
     * @param slot     A slot index.
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @return The amount accepted, including what is destroyed.
     */
    public long insertAutomated(int slot, ItemStack type, long amount, boolean simulate) {
        return insertAutomated(slot, type, amount, simulate, false);
    }

    /**
     * {@link #insertAutomated(int, ItemStack, long, boolean)}, optionally voiding like every slot is voiding.
     *
     * @param slot     A slot index.
     * @param type     The item type, its count is ignored.
     * @param amount   The amount to insert.
     * @param simulate If the storage must not change.
     * @param voidFull If any held type is voided, as through a Void wall.
     * @return The amount accepted, including what is destroyed.
     */
    public long insertAutomated(int slot, ItemStack type, long amount, boolean simulate, boolean voidFull) {
        long inserted = insert(slot, type, amount, simulate);
        DeepSlot deepSlot = slots[slot];
        if (inserted < amount && canAccept(slot, type)
            && (deepSlot.isVoiding() || voidFull)
            && (deepSlot.matches(getStoredType(type)) || inserted > 0)) {
            // In simulation this slot still has its original free space. Only test the other slots.
            for (int i = 0; i < slots.length; i++) {
                if (i != slot && !slots[i].isEmpty() && insert(i, type, 1, true) > 0) return inserted;
            }
            return amount;
        }
        return inserted;
    }

    private boolean holds(ItemStack type) {
        ItemStack stored = getStoredType(type);
        for (int i = 0; i < slots.length && i < slotLimit; i++) {
            DeepSlot deepSlot = slots[i];
            if (deepSlot.matches(stored) && !changedFamily(deepSlot)) {
                return true;
            }
        }
        return false;
    }

    private long insertIntoSlotsHolding(ItemStack type, long amount, boolean simulate) {
        long inserted = 0;
        ItemStack stored = getStoredType(type);
        for (int slot = 0; slot < slots.length && inserted < amount; slot++) {
            if (slots[slot].matches(stored)) {
                inserted += insert(slot, type, amount - inserted, simulate);
            }
        }
        return inserted;
    }

    /**
     * @param slot A slot index.
     * @param form The item of the compression form to extract in, or null for the default.
     */
    public void setCompressionForm(int slot, ItemStack form) {
        DeepSlot deepSlot = slots[slot];
        if (!deepSlot.isEmpty() && !Stacks.same(
            deepSlot.getCompressionForm()
                .orElse(null),
            form)) {
            setSlot(slot, deepSlot.withCompressionForm(form));
        }
    }

    /**
     * @param slotCount A new slot count.
     * @return Filled slots that would be dropped.
     */
    public ResizeResult validateSlotCount(int slotCount) {
        List<Integer> offending = Lists.newArrayList();
        for (int slot = Math.max(0, slotCount); slot < slots.length; slot++) {
            if (slots[slot].getCount() > 0 || slots[slot].getRemainder() > 0) {
                offending.add(slot);
            }
        }
        return ResizeResult.of(offending);
    }

    /**
     * Change the slot count if no filled slot would be dropped.
     *
     * @param slotCount A new slot count.
     * @return The validation result, the storage is unchanged if not ok.
     */
    public ResizeResult setSlotCount(int slotCount) {
        ResizeResult result = validateSlotCount(slotCount);
        if (result.isOk() && slotCount != slots.length) {
            int oldCount = slots.length;
            slots = Arrays.copyOf(slots, slotCount);
            for (int slot = oldCount; slot < slotCount; slot++) {
                slots[slot] = DeepSlot.EMPTY;
            }
            dirty.clear(slotCount, Math.max(slotCount, oldCount));
            changed(-1);
        }
        return result;
    }

    /**
     * @param newProfile A new capacity profile.
     * @return Slots whose contents would exceed their new capacity.
     */
    public ResizeResult validateProfile(CapacityProfile newProfile) {
        List<Integer> offending = Lists.newArrayList();
        for (int slot = 0; slot < slots.length; slot++) {
            DeepSlot deepSlot = slots[slot];
            if (!deepSlot.isEmpty() && exceeds(
                deepSlot,
                newProfile.capacityFor(
                    deepSlot.getPrototype()
                        .getMaxStackSize()))) {
                offending.add(slot);
            }
        }
        return ResizeResult.of(offending);
    }

    /**
     * Change the capacity profile if all contents still fit.
     *
     * @param newProfile A new capacity profile.
     * @return The validation result, the storage is unchanged if not ok.
     */
    public ResizeResult setProfile(CapacityProfile newProfile) {
        ResizeResult result = validateProfile(newProfile);
        if (result.isOk()) {
            forceProfile(newProfile);
        }
        return result;
    }

    /**
     * Change the capacity profile unconditionally, used when the structure re-forms smaller or
     * config values were lowered. Over-capacity slots become extract-only.
     *
     * @param newProfile A new capacity profile.
     * @return The slots that are now extract-only.
     */
    public ResizeResult forceProfile(CapacityProfile newProfile) {
        ResizeResult result = validateProfile(newProfile);
        if (!newProfile.equals(this.profile)) {
            this.profile = newProfile;
            changed(-1);
        }
        return result;
    }

    /**
     * @param listener Called with a slot index after a slot changed, or -1 after the layout or capacity changed.
     */
    public void addListener(IntConsumer listener) {
        listeners.add(listener);
    }

    public void removeListener(IntConsumer listener) {
        listeners.remove(listener);
    }

    /**
     * @return If slots changed since the last {@link #drainDirtySlots()}.
     */
    public boolean hasDirtySlots() {
        return !dirty.isEmpty();
    }

    /**
     * @return The slots that changed since the last call, in ascending order.
     */
    public int[] drainDirtySlots() {
        int[] result = dirty.stream()
            .toArray();
        dirty.clear();
        return result;
    }

    /**
     * Mark all slots dirty, for a full resync.
     */
    public void markAllDirty() {
        dirty.set(0, slots.length);
    }

    /**
     * @return A copy of all slots, to roll back to with {@link #restoreSlots(DeepSlot[])}.
     */
    public DeepSlot[] snapshotSlots() {
        return slots.clone();
    }

    /**
     * Roll back to a snapshot of the same slot count. Restored slots count as changes.
     *
     * @param snapshot A result of {@link #snapshotSlots()}.
     */
    public void restoreSlots(DeepSlot[] snapshot) {
        if (snapshot.length != slots.length) {
            throw new IllegalArgumentException(
                "Snapshot has " + snapshot.length + " slots, storage has " + slots.length);
        }
        for (int slot = 0; slot < snapshot.length; slot++) {
            setSlot(slot, snapshot[slot]);
        }
    }

    /** Restore the exact slot including lock, compression and over-capacity state after a rejected pull. */
    public void restoreSlot(int index, DeepSlot previous) {
        setSlot(index, previous);
    }

    protected void setSlot(int slot, DeepSlot deepSlot) {
        if (!slots[slot].equals(deepSlot)) {
            slots[slot] = deepSlot;
            dirty.set(slot);
            changed(slot);
        }
    }

    protected void changed(int slot) {
        state++;
        for (IntConsumer listener : listeners) {
            listener.accept(slot);
        }
    }
}
