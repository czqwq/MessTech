package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

/**
 * Separate empty input and extraction-only output slots. Vanilla hoppers mutate non-empty
 * stacks directly, which would silently discard inserts into a deep slot snapshot.
 */
public class PortTile extends ChestTile implements ISidedInventory {

    // GTNHLib may return a partial stack after marking the inventory dirty.
    private record Withdrawal(ChestStorage owner, int slot, int state, long tick, DeepSlot previous, ItemStack visible,
        int amount, boolean hopper) {}

    private Withdrawal lastWithdrawal;

    @Override
    void bind(CoreTile core) {
        lastWithdrawal = null;
        super.bind(core);
    }

    @Override
    public void markDirty() {
        if (lastWithdrawal != null && lastWithdrawal.hopper) lastWithdrawal = null;
        super.markDirty();
    }

    long transferTick() {
        return worldObj.getTotalWorldTime();
    }

    private ChestStorage storage() {
        CoreTile owner = core();
        return owner == null ? null : owner.storage;
    }

    boolean allowed(ChestStorage storage, ItemStack type) {
        if (type == null) return false;
        boolean any = false;
        for (ItemStack filter : filters) {
            if (filter == null) continue;
            any = true;
            if (Stacks.same(storage.getStoredType(filter), storage.getStoredType(type))) return true;
        }
        return !any;
    }

    ItemStack output(ChestStorage storage, int slot) {
        ItemStack type = storage.getExtractionType(slot);
        if (type == null) return null;
        boolean filtered = false;
        for (ItemStack filter : filters) {
            if (filter == null) continue;
            filtered = true;
            if (storage.holdsForm(slot, filter) && storage.getAvailable(slot, filter) > 0) return filter;
        }
        return filtered ? null : type;
    }

    public int getSizeInventory() {
        ChestStorage storage = storage();
        return storage == null ? 0 : storage.getSlotCount() + 1;
    }

    public ItemStack getStackInSlot(int slot) {
        ChestStorage storage = storage();
        if (storage == null || slot <= 0 || slot > storage.getSlotCount() || mode == 1) return null;
        ItemStack type = output(storage, slot - 1);
        if (type == null) return null;
        return Stacks.copy(type, (int) Math.min(type.getMaxStackSize(), storage.getAvailable(slot - 1, type)));
    }

    public ItemStack decrStackSize(int slot, int amount) {
        ItemStack available = getStackInSlot(slot);
        if (available == null || amount <= 0) return null;
        return withdraw(storage(), slot, available, amount, true);
    }

    private ItemStack withdraw(ChestStorage storage, int slot, ItemStack available, int amount, boolean hopper) {
        DeepSlot previous = storage.getSlot(slot - 1);
        int n = (int) storage.extract(slot - 1, available, Math.min(available.stackSize, amount), false);
        lastWithdrawal = n == 0 ? null
            : new Withdrawal(storage, slot, storage.getState(), transferTick(), previous, available, n, hopper);
        return Stacks.copy(available, n);
    }

    public void setInventorySlotContents(int slot, ItemStack stack) {
        ChestStorage storage = storage();
        if (storage == null) return;
        if (slot == 0) {
            if (isItemValidForSlot(0, stack))
                storage.insertAutomated(stack, stack.stackSize, false, block().part == Part.VOID);
            return;
        }
        if (slot < 1 || slot > storage.getSlotCount()) return;
        ItemStack visible = getStackInSlot(slot);
        Withdrawal prior = lastWithdrawal;
        lastWithdrawal = null;
        if (prior != null && prior.owner == storage
            && prior.slot == slot
            && prior.state == storage.getState()
            && prior.tick == transferTick()
            && Stacks.same(stack, prior.visible)) {
            // A failed hopper pull restores the original view. GT adds rejected items to a fresh view.
            int returned = prior.hopper && ItemStack.areItemStacksEqual(stack, prior.visible) ? prior.amount
                : stack.stackSize - (Stacks.same(stack, visible) ? visible.stackSize : 0);
            if (returned > 0 && returned <= prior.amount) {
                storage.restoreSlot(slot - 1, prior.previous);
                if (returned < prior.amount) storage.extract(slot - 1, stack, prior.amount - returned, false);
                return;
            }
        }
        // Ender IO and GT replace the visible stack with its remainder. A null write
        // withdraws only the visible stack, never the full deep slot.
        if (visible != null && (stack == null || Stacks.same(stack, visible))) {
            int remaining = stack == null ? 0 : Math.max(0, stack.stackSize);
            if (remaining < visible.stackSize) withdraw(storage, slot, visible, visible.stackSize - remaining, false);
        }
    }

    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        ChestStorage storage = storage();
        return slot == 0 && storage != null
            && mode != 2
            && allowed(storage, stack)
            && stack.stackSize > 0
            && storage.insertAutomated(stack, stack.stackSize, true, block().part == Part.VOID) == stack.stackSize;
    }

    public int[] getAccessibleSlotsFromSide(int side) {
        int[] slots = new int[getSizeInventory()];
        for (int i = 0; i < slots.length; i++) slots[i] = i;
        return slots;
    }

    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        return isItemValidForSlot(slot, stack);
    }

    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        return stack != null && Stacks.same(getStackInSlot(slot), stack);
    }

    public boolean isUseableByPlayer(EntityPlayer p) {
        return core() != null && getDistanceFrom(p.posX, p.posY, p.posZ) <= 64;
    }

    public ItemStack getStackInSlotOnClosing(int slot) {
        return null;
    }

    public String getInventoryName() {
        return "container.colossalchests2.chest";
    }

    public boolean hasCustomInventoryName() {
        return false;
    }

    public int getInventoryStackLimit() {
        return 64;
    }

    public void openInventory() {}

    public void closeInventory() {}
}
