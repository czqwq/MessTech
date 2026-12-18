package com.appliedbotania.ae2;

import net.minecraft.item.ItemStack;

import com.appliedbotania.item.ItemManaStorageCell;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.data.IItemList;

final class ManaCellInventory implements IMEInventoryHandler<ManaStack> {

    final ItemStack stack;
    final ItemManaStorageCell cell;
    private final ISaveProvider host;
    private net.minecraft.nbt.NBTBase upgrades;
    private int generation;
    private long reservedSpace;

    void finishDraw(long amount, boolean success) {
        reservedSpace -= amount;
        if (!success) update(cell.stored(stack) + amount);
    }

    int generationRate() {
        // StackUpgradeInventory replaces this tag when a card is changed.
        var current = stack.hasTagCompound() ? stack.getTagCompound()
            .getTag("upgrades") : null;
        if (current != upgrades) {
            upgrades = current;
            generation = cell.rate(stack, null);
        }
        return generation;
    }

    ManaCellInventory(ItemStack stack, ISaveProvider host) {
        this.stack = stack;
        this.cell = (ItemManaStorageCell) stack.getItem();
        this.host = host;
    }

    private void update(long amount) {
        cell.store(stack, amount);
        if (host != null) host.saveChanges(this);
    }

    public ManaStack injectItems(ManaStack input, Actionable mode, BaseActionSource source) {
        if (input == null || input.getStackSize() <= 0) return input;
        long stored = cell.stored(stack);
        long inserted = Math.min(cell.capacity - stored - reservedSpace, input.getStackSize());
        if (inserted > 0 && mode == Actionable.MODULATE) update(stored + inserted);
        return inserted == input.getStackSize() ? null
            : input.copy()
                .setStackSize(input.getStackSize() - inserted);
    }

    public ManaStack extractItems(ManaStack request, Actionable mode, BaseActionSource source) {
        if (request == null || request.getStackSize() <= 0) return null;
        long stored = cell.stored(stack);
        long extracted = Math.min(stored, request.getStackSize());
        if (extracted == 0) return null;
        if (source instanceof WirelessManaRequests.Draw draw && draw.exact) {
            if (mode == Actionable.SIMULATE) draw.simulated += extracted;
            else {
                reservedSpace += extracted;
                draw.debits.merge(this, extracted, Long::sum);
            }
        }
        if (mode == Actionable.MODULATE) update(stored - extracted);
        return new ManaStack(extracted);
    }

    public IItemList<ManaStack> getAvailableItems(IItemList<ManaStack> out, int iteration) {
        long amount = cell.stored(stack);
        if (amount > 0) out.add(new ManaStack(amount));
        return out;
    }

    public ManaStorageChannel getStackType() {
        return ManaStorageChannel.INSTANCE;
    }

    public AccessRestriction getAccess() {
        return AccessRestriction.READ_WRITE;
    }

    public boolean isPrioritized(ManaStack input) {
        return true;
    }

    public boolean canAccept(ManaStack input) {
        return input != null && cell.stored(stack) + reservedSpace < cell.capacity;
    }

    public int getPriority() {
        return 0;
    }

    public int getSlot() {
        return 0;
    }

    public boolean validForPass(int pass) {
        return true;
    }
}
