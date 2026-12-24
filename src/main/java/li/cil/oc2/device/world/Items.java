/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;

import cpw.mods.fml.common.eventhandler.Event;
import li.cil.oc2.Content;
import li.cil.oc2.OC2;

/** Sided 1.7.10 inventories and open-space item transfers. Each operation moves at most one stack. */
final class Items {

    static final int ANY = -1;
    static final int HIDDEN = -2;
    // Limit automatic searches through very large or virtual inventories. Explicitly addressed slots remain usable.
    static final int MAX_PROBES = 65_536;

    private Items() {}

    static boolean empty(ItemStack stack) {
        return stack == null || stack.getItem() == null || stack.stackSize <= 0;
    }

    static boolean same(ItemStack a, ItemStack b) {
        return a != null && b != null && a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    static ItemStack sized(ItemStack stack, int count) {
        ItemStack copy = stack.copy();
        copy.stackSize = count;
        return copy;
    }

    interface Port {

        Object identity();

        int size();

        ItemStack peek(int slot);

        int limit(int slot);

        ItemStack extract(int slot, int count, boolean simulate);

        int insert(int slot, ItemStack stack, boolean simulate);

        default int index(int slot) {
            return WorldDevices.check(slot, size());
        }

        default int restore(int slot, ItemStack stack) {
            return insert(slot, stack, false);
        }
    }

    static Inventory internal(IInventory inventory) {
        if (inventory == null) throw new IllegalArgumentException("missing inventory");
        return new Inventory(inventory, null);
    }

    /** A machine's exposed inventory has no world identity of its own. Validate the owner on every access. */
    private record Machine(Object owner, BooleanSupplier present, Runnable saveCards) {}

    static Inventory machine(IInventory inventory, Object owner, BooleanSupplier present, BooleanSupplier writable,
        Runnable saveCards) {
        return new Inventory(inventory, null, writable, new Machine(owner, present, saveCards));
    }

    static final class Inventory implements Port {

        private final IInventory inventory;
        private final ISidedInventory sided;
        private final int face;
        private final int[] slots;
        private final BooleanSupplier writable;
        private final Machine machine;
        private boolean saved;

        Inventory(IInventory inventory, ForgeDirection side) {
            this(inventory, side, () -> true);
        }

        Inventory(IInventory inventory, ForgeDirection side, BooleanSupplier writable) {
            this(inventory, side, writable, null);
        }

        private Inventory(IInventory inventory, ForgeDirection side, BooleanSupplier writable, Machine machine) {
            this.inventory = inventory;
            this.machine = machine;
            this.sided = side != null && inventory instanceof ISidedInventory s ? s : null;
            this.face = side == null ? -1 : side.ordinal();
            int[] visible = sided == null ? null : sided.getAccessibleSlotsFromSide(face);
            // Some handlers recycle their face array. A second query must not retarget an in-flight operation.
            this.slots = visible == null ? null : visible.clone();
            this.writable = writable;
        }

        @Override
        public Object identity() {
            return inventory;
        }

        Object owner() {
            return machine == null ? inventory : machine.owner;
        }

        @Override
        public int size() {
            if (!valid()) return 0;
            if (sided != null) return slots == null ? 0 : slots.length;
            return Math.max(0, inventory.getSizeInventory());
        }

        private boolean valid() {
            if (machine != null && !machine.present.getAsBoolean()) return false;
            if (inventory instanceof TileEntity tile && tile.isInvalid()) return false;
            return !(inventory instanceof Entity entity) || !entity.isDead;
        }

        private boolean transferable() {
            return machine == null || valid() && writable.getAsBoolean();
        }

        private boolean prepare(int slot) {
            if (!transferable()) return false;
            // The first extraction preview must see the same card state as HardwareInventory.decrStackSize.
            if (machine != null && machine.saveCards != null
                && !saved
                && (slot == 0 || slot >= inventory.getSizeInventory() - 4)
                && !empty(inventory.getStackInSlot(slot))) {
                machine.saveCards.run();
                saved = true;
                return transferable();
            }
            return true;
        }

        ItemStack snapshotForTransfer(int slot) {
            return prepare(index(slot)) ? ItemStack.copyItemStack(peek(slot)) : null;
        }

        // OC1 analytics address physical slots, including output slots invisible to automation on this face.
        int physicalSize() {
            return valid() ? Math.max(0, inventory.getSizeInventory()) : 0;
        }

        ItemStack physicalStack(int slot) {
            return inventory.getStackInSlot(WorldDevices.check(slot, physicalSize()));
        }

        int physicalCount(int slot, boolean maximum) {
            ItemStack stack = physicalStack(slot);
            if (stack == null || stack.getItem() == null) return 0;
            // OC1 can inspect the type of a zero-count GT configuration stack without making it extractable.
            return maximum ? stack.copy()
                .getMaxStackSize() : Math.max(0, stack.stackSize);
        }

        boolean rename(int physical, String label) {
            if (label == null) throw new IllegalArgumentException("missing label");
            label = label.trim();
            if (label.length() > 256 || !label.equals(ChatAllowedCharacters.filerAllowedCharacters(label))) {
                throw new IllegalArgumentException("invalid item label");
            }
            int slot = visibleSlot(physical);
            if (slot < 0 || !writable.getAsBoolean()) return false;
            ItemStack original = snapshotForTransfer(slot);
            if (empty(original) || original.stackSize > limit(slot)
                || !ItemStack.areItemStacksEqual(original, extract(slot, original.stackSize, true))) return false;
            ItemStack renamed = original.copy();
            if (label.isEmpty()) {
                if (renamed.hasDisplayName()) renamed.func_135074_t();
            } else renamed.setStackDisplayName(label);
            if (!Content.fitsPacket(renamed) || !accepts(physical, renamed.copy()) || !writable.getAsBoolean()) {
                return false;
            }
            ItemStack live = physicalStack(physical);
            if (!ItemStack.areItemStacksEqual(original, live)) return false;
            // Only transfer the display metadata. Never pass a new stack to a machine that may unify or consume it.
            live.setTagCompound(renamed.getTagCompound());
            if (!ItemStack.areItemStacksEqual(renamed, inventory.getStackInSlot(physical))) return false;
            changed();
            return true;
        }

        int physicalLimit(int slot) {
            WorldDevices.check(slot, physicalSize());
            return Math.max(0, inventory.getInventoryStackLimit());
        }

        int visibleSlot(int physical) {
            if (physical == ANY) return ANY;
            WorldDevices.check(physical, physicalSize());
            if (sided == null) return physical;
            if (slots != null) {
                for (int i = 0; i < slots.length; i++) {
                    if (slots[i] == physical) return i;
                }
            }
            return HIDDEN;
        }

        @Override
        public int index(int slot) {
            WorldDevices.check(slot, size());
            return slots == null ? slot : WorldDevices.check(slots[slot], inventory.getSizeInventory());
        }

        @Override
        public ItemStack peek(int slot) {
            return inventory.getStackInSlot(index(slot));
        }

        @Override
        public int limit(int slot) {
            index(slot);
            return Math.max(0, inventory.getInventoryStackLimit());
        }

        @Override
        public ItemStack extract(int slot, int count, boolean simulate) {
            int raw = index(slot);
            if (count <= 0 || !prepare(raw)) return null;
            ItemStack stack = inventory.getStackInSlot(raw);
            if (empty(stack) || inventory.getInventoryStackLimit() <= 0
                || sided != null && !sided.canExtractItem(raw, stack.copy(), face)) return null;
            int amount = Math.min(count, Math.min(stack.stackSize, stack.getMaxStackSize()));
            if (amount <= 0) return null;
            if (simulate) return sized(stack, amount);
            if (!writable.getAsBoolean() || !ItemStack.areItemStacksEqual(stack, inventory.getStackInSlot(raw))) {
                return null;
            }
            // Vanilla inventories may throw from an inventory listener after the decrement already succeeded.
            ItemStack before = stack.copy();
            ItemStack taken;
            try {
                taken = inventory.decrStackSize(raw, amount);
            } catch (RuntimeException error) {
                if (!valid() || !writable.getAsBoolean()) throw error;
                ItemStack after = inventory.getStackInSlot(raw);
                if (after != null && !same(before, after)) throw error;
                int removed = before.stackSize - (after == null ? 0 : after.stackSize);
                if (removed <= 0 || removed > amount) throw error;
                OC2.LOG.warn("Inventory failed after extraction, using the visible change", error);
                taken = sized(before, removed);
            }
            if (empty(taken)) return null;
            changed();
            return taken;
        }

        private void changed() {
            try {
                inventory.markDirty();
            } catch (RuntimeException error) {
                // The mutation has already happened. A failed neighbor notification must not refund it.
                OC2.LOG.warn("Inventory failed to notify neighbors after a transfer", error);
            }
        }

        private boolean accepts(int raw, ItemStack stack) {
            return inventory.isItemValidForSlot(raw, stack) && (sided == null || sided.canInsertItem(raw, stack, face));
        }

        boolean canReceive(int slot, ItemStack result) {
            return !empty(result) && result.stackSize <= Math.min(limit(slot), result.getMaxStackSize())
                && writable.getAsBoolean()
                && accepts(index(slot), result.copy());
        }

        @Override
        public int insert(int slot, ItemStack stack, boolean simulate) {
            int raw = index(slot);
            if (empty(stack) || !transferable() || !accepts(raw, stack.copy())) return 0;
            return put(raw, stack, simulate);
        }

        @Override
        public int restore(int slot, ItemStack stack) {
            // Like vanilla hoppers, put an unaccepted part back into its original slot, even for an output slot.
            // This rollback never accepts guest-provided stacks or writes a different slot.
            if (slot < 0 || slot >= size()) return 0;
            return put(index(slot), stack, false);
        }

        private int put(int raw, ItemStack stack, boolean simulate) {
            ItemStack previous = inventory.getStackInSlot(raw);
            // Zero-count ghost stacks in GTNH are occupied configuration slots.
            if (previous != null && (empty(previous) || !previous.isStackable() || !same(previous, stack))) return 0;
            int before = previous == null ? 0 : previous.stackSize;
            int limit = Math.min(inventory.getInventoryStackLimit(), stack.getMaxStackSize());
            if (limit <= before) return 0;
            int amount = Math.min(stack.stackSize, limit - before);
            if (simulate || amount <= 0) return amount;
            if (!writable.getAsBoolean()) return 0;
            ItemStack current = inventory.getStackInSlot(raw);
            if (before == 0 ? current != null : !same(current, stack) || current.stackSize != before) return 0;
            try {
                inventory.setInventorySlotContents(raw, sized(stack, before + amount));
            } catch (RuntimeException error) {
                // Some handlers throw from a callback after committing a partial write.
                OC2.LOG.warn("Inventory setter failed, checking the committed amount", error);
            }
            ItemStack after;
            try {
                after = inventory.getStackInSlot(raw);
            } catch (RuntimeException error) {
                // Do not refund a potentially successful write to an inventory that disappeared on insertion.
                OC2.LOG.warn("Cannot inspect inventory after insertion", error);
                return amount;
            }
            // GT5U unifies ore dictionary stacks on insert. Refunding a renamed stack would duplicate it.
            if (empty(after) || after.stackSize <= before) return 0;
            changed();
            return Math.min(amount, after.stackSize - before);
        }
    }

    static final class Ground implements Port {

        private final WorldAccess target;

        Ground(WorldAccess target) {
            this.target = target;
        }

        @Override
        public Object identity() {
            return target;
        }

        @Override
        public int size() {
            return 1;
        }

        @Override
        public ItemStack peek(int slot) {
            return null;
        }

        @Override
        public int limit(int slot) {
            return 64;
        }

        @Override
        public ItemStack extract(int slot, int count, boolean simulate) {
            if (count <= 0 || !target.loaded()) return null;
            ItemStack result = null;
            for (EntityItem entity : target.world.getEntitiesWithinAABB(EntityItem.class, target.bounds())) {
                if (!available(entity)) continue;
                ItemStack stack = entity.getEntityItem();
                if (empty(stack) || result != null && !same(stack, result)) continue;
                if (!simulate) {
                    ItemStack original = stack.copy();
                    EntityItemPickupEvent event = new EntityItemPickupEvent(target.player(), entity);
                    if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() != Event.Result.DEFAULT) continue;
                    if (!available(entity) || entity.getEntityItem() != stack
                        || empty(stack)
                        || !same(stack, original)) {
                        continue;
                    }
                }
                if (result == null) result = sized(stack, 0);
                int max = Math.min(count, result.getMaxStackSize());
                int take = Math.min(max - result.stackSize, stack.stackSize);
                if (take <= 0) break;
                result.stackSize += take;
                if (!simulate) {
                    if (take == stack.stackSize) entity.setDead();
                    else entity.setEntityItemStack(sized(stack, stack.stackSize - take));
                }
                if (result.stackSize == max) break;
            }
            return result;
        }

        private boolean available(EntityItem entity) {
            return !entity.isDead && entity.delayBeforeCanPickup <= 0
                && entity.worldObj == target.world
                && (entity.func_145798_i() == null || entity.lifespan - entity.age <= 200)
                && target.loaded()
                && entity.boundingBox.intersectsWith(target.bounds());
        }

        @Override
        public int insert(int slot, ItemStack stack, boolean simulate) {
            if (!target.loaded() || target.block()
                .getCollisionBoundingBoxFromPool(target.world, target.x, target.y, target.z) != null) return 0;
            return simulate || drop(target.world, target.x, target.y, target.z, stack) ? stack.stackSize : 0;
        }
    }

    static boolean drop(World world, int x, int y, int z, ItemStack stack) {
        if (!world.blockExists(x, y, z) || empty(stack)) return false;
        EntityItem entity = new EntityItem(world, x + 0.5, y + 0.5, z + 0.5, stack.copy());
        entity.motionX = entity.motionY = entity.motionZ = 0;
        entity.delayBeforeCanPickup = 10;
        return world.spawnEntityInWorld(entity);
    }

    private static void validate(List<Port> ports, int slot) {
        if (ports.isEmpty()) throw new IllegalArgumentException("no accessible inventory or open space");
        if (slot == ANY) return;
        for (Port port : ports) {
            if (slot >= 0 && slot < port.size()) return;
        }
        throw new IllegalArgumentException("slot out of range: " + slot);
    }

    static int transfer(List<Port> sources, int from, List<Port> targets, int into, int start, int count,
        Consumer<ItemStack> overflow) {
        return transfer(sources, from, targets, into, start, count, overflow, false);
    }

    static int transferPhysical(Inventory source, int from, Inventory target, int into, int start, int count,
        Consumer<ItemStack> overflow) {
        int sourceSlot = source.visibleSlot(from);
        int targetSlot = target.visibleSlot(into);
        if (sourceSlot == HIDDEN || targetSlot == HIDDEN) return 0;
        return transfer(
            Collections.singletonList(source),
            sourceSlot,
            Collections.singletonList(target),
            targetSlot,
            start,
            count,
            overflow,
            true);
    }

    private static int transfer(List<Port> sources, int from, List<Port> targets, int into, int start, int count,
        Consumer<ItemStack> overflow, boolean spread) {
        validate(sources, from);
        validate(targets, into);
        if (count <= 0) return 0;
        int budget = MAX_PROBES;
        for (Port source : sources) {
            if (from >= source.size()) continue;
            int sourceSlots = from == ANY ? source.size() : 1;
            for (int i = 0; i < sourceSlots; i++) {
                if (--budget < 0) throw new IllegalArgumentException("specify source and target slots");
                int sourceSlot = from == ANY ? i : from;
                ItemStack available = source.extract(sourceSlot, count, true);
                if (empty(available)) continue;
                int moved = 0;
                for (Port target : targets) {
                    int size = target.size();
                    if (into >= size) continue;
                    int targetSlots = into == ANY ? size : 1;
                    // Search matching stacks before empty slots, starting at the robot's selected slot.
                    for (int pass = 0; pass < (into == ANY ? 2 : 1); pass++) {
                        for (int j = 0; j < targetSlots; j++) {
                            if (--budget < 0) {
                                if (moved > 0) return moved;
                                throw new IllegalArgumentException("specify source and target slots");
                            }
                            int targetSlot = into == ANY ? (int) (((long) j + start) % size) : into;
                            if (source.identity() == target.identity()
                                && source.index(sourceSlot) == target.index(targetSlot)) continue;
                            if (into == ANY) {
                                ItemStack present = target.peek(targetSlot);
                                if (pass == 0 ? !same(present, available) : present != null) continue;
                            }
                            int accepted = target.insert(targetSlot, available, true);
                            if (accepted > 0) {
                                int transferred = commit(
                                    source,
                                    sourceSlot,
                                    target,
                                    targetSlot,
                                    available,
                                    accepted,
                                    overflow);
                                moved += transferred;
                                if (!spread || into != ANY
                                    || transferred != accepted
                                    || transferred >= available.stackSize) {
                                    return moved;
                                }
                                // OC1 can split the first matching source stack over multiple destination slots.
                                int remaining = available.stackSize - transferred;
                                ItemStack current = source.extract(sourceSlot, remaining, true);
                                if (empty(current) || !same(available, current)) return moved;
                                available = sized(available, Math.min(current.stackSize, remaining));
                            }
                        }
                    }
                }
                if (moved > 0) return moved;
            }
        }
        return 0;
    }

    private static int commit(Port source, int from, Port target, int into, ItemStack available, int accepted,
        Consumer<ItemStack> overflow) {
        int requested = Math.min(available.stackSize, accepted);
        ItemStack removed = source.extract(from, requested, false);
        if (empty(removed)) return 0;
        int inserted = 0;
        try {
            if (same(available, removed) && into < target.size()) {
                int amount = Math.min(removed.stackSize, requested);
                inserted = Math.max(0, Math.min(amount, target.insert(into, sized(removed, amount), false)));
            }
            return inserted;
        } finally {
            restore(source, from, removed, removed.stackSize - inserted, overflow);
        }
    }

    static void restore(Port source, int slot, ItemStack stack, int remaining, Consumer<ItemStack> overflow) {
        if (remaining <= 0) return;
        int restored = 0;
        try {
            restored = Math.max(0, source.restore(slot, sized(stack, remaining)));
        } catch (RuntimeException error) {
            OC2.LOG.warn("Inventory refused a transfer rollback", error);
        }
        if (restored < remaining) overflow.accept(sized(stack, remaining - restored));
    }

    static boolean swap(Inventory source, int from, Inventory target, int into, boolean safe,
        Consumer<ItemStack> overflow) {
        if (from < 0 || into < 0) throw new IllegalArgumentException("invalid slot");
        if (!source.transferable() || !target.transferable()) return false;
        int first = source.visibleSlot(from);
        int second = target.visibleSlot(into);
        if (first == HIDDEN || second == HIDDEN) return false;
        SwapPart left = new SwapPart(source, first, target, second);
        SwapPart right = new SwapPart(target, second, source, first);
        if (safe && (left.original == null || right.original == null)) return false;
        if (source.identity() == target.identity() && from == into) return true;
        if (!left.allowed() || !right.allowed()) return false;
        boolean success = false;
        try {
            success = left.take() && right.take() && left.place() && right.place();
            return success;
        } finally {
            if (!success) {
                // Reclaim both partial writes before restoring either slot. Never refund a committed insertion.
                ItemStack firstRecovered = left.recover();
                ItemStack secondRecovered = right.recover();
                left.undo(firstRecovered, overflow);
                right.undo(secondRecovered, overflow);
            }
        }
    }

    private static final class SwapPart {

        private final Inventory source;
        private final int from;
        private final Inventory target;
        private final int into;
        private final ItemStack original;
        private ItemStack held;
        private int placed;

        private SwapPart(Inventory source, int from, Inventory target, int into) {
            this.source = source;
            this.from = from;
            this.target = target;
            this.into = into;
            this.original = source.snapshotForTransfer(from);
        }

        private boolean allowed() {
            if (original == null) return true;
            return !empty(original) && original.stackSize <= target.limit(into)
                && target.accepts(target.index(into), original.copy())
                && ItemStack.areItemStacksEqual(original, source.extract(from, original.stackSize, true));
        }

        private boolean take() {
            if (original == null) return source.peek(from) == null;
            if (!ItemStack.areItemStacksEqual(original, source.peek(from))) return false;
            held = source.extract(from, original.stackSize, false);
            return ItemStack.areItemStacksEqual(original, held) && source.peek(from) == null;
        }

        private boolean place() {
            if (held == null) return true;
            if (target.peek(into) != null) return false;
            placed = target.insert(into, held.copy(), false);
            return placed == held.stackSize;
        }

        private ItemStack recover() {
            if (placed <= 0) return null;
            try {
                ItemStack written = target.peek(into);
                if (same(written, held) && written.stackSize == placed) return target.extract(into, placed, false);
            } catch (RuntimeException error) {
                OC2.LOG.warn("Inventory refused to return a partial swap", error);
            }
            return null;
        }

        private void undo(ItemStack recovered, Consumer<ItemStack> overflow) {
            if (!empty(recovered)) restore(source, from, recovered, recovered.stackSize, overflow);
            if (!empty(held)) restore(source, from, held, held.stackSize - placed, overflow);
        }
    }
}
