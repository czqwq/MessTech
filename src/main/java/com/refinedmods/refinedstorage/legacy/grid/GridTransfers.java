package com.refinedmods.refinedstorage.legacy.grid;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/**
 * Only real server slots and the server's carried stack may supply resources. Vanilla's inventory helper can
 * discard remainders for creative players, and cannot exclude the hotbar slot that holds a wireless grid.
 */
final class GridTransfers {

    private static final String PENDING_FLUID = "refinedstorage:grid_remainder";
    private final GridContainer menu;
    private final RSContext context;
    private final EntityPlayer player;
    private final RSPlayerActor actor;
    private final RootStorage storage;

    GridTransfers(GridContainer menu, RootStorage storage) {
        this.menu = menu;
        this.context = menu.context;
        this.player = context.player;
        this.actor = RSPlayerActor.of(player);
        this.storage = storage;
    }

    private boolean check(Permission permission, boolean simulate) {
        boolean insert = permission == Permission.INSERT;
        int cost = menu.portable ? insert ? RSEnergy.portableInsert() : RSEnergy.portableExtract()
            : RSWireless.gridCost(insert);
        if (simulate && !context.allows(permission)) {
            menu.notice("denied");
            return false;
        }
        if (!context.charge(cost, simulate)) {
            menu.notice("power");
            return false;
        }
        return true;
    }

    void storeCursor(boolean single) {
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor == null || cursor.stackSize <= 0 || !check(Permission.INSERT, true)) return;
        FluidStack fluid = single ? RSFluids.contained(cursor) : null;
        if (fluid != null) {
            drain(cursor.copy(), fluid);
            return;
        }
        insert(null, cursor, single);
    }

    boolean storeSlot(Slot slot, boolean single) {
        if (slot == null || slot.inventory != player.inventory
            || context.locked(slot)
            || !slot.canTakeStack(player)
            || !slot.getHasStack()
            || !check(Permission.INSERT, true)) return false;
        return insert(slot, slot.getStack(), single);
    }

    private boolean insert(Slot slot, ItemStack stack, boolean single) {
        RSKey key = RSKey.of(stack);
        if (key == null || stack.stackSize <= 0) return false;
        int offered = single ? 1 : stack.stackSize;
        if (!reserve(slot, key, offered)) return false;
        int moved = 0;
        try {
            moved = (int) storage.insert(key, offered, Action.EXECUTE, actor);
        } finally {
            if (moved < offered) returnTo(slot, key.item(offered - moved));
        }
        if (moved <= 0) {
            menu.notice("full");
            return false;
        }
        check(Permission.INSERT, false);
        return true;
    }

    // An external storage can expose this very player inventory. Debit the actual source first and only
    // merge the unaccepted portion back after the handler returns. A null slot means the carried stack.
    private boolean reserve(Slot slot, RSKey expected, int amount) {
        ItemStack current = slot == null ? player.inventory.getItemStack() : slot.getStack();
        if (expected == null || !expected.sameItem(current) || current.stackSize < amount) return false;
        set(slot, remainder(current, amount));
        return true;
    }

    private void set(Slot slot, ItemStack stack) {
        if (slot == null) player.inventory.setItemStack(stack);
        else slot.putStack(stack);
    }

    private void returnTo(Slot slot, ItemStack item) {
        if (slot == null && player.openContainer != menu) {
            give(item);
            return;
        }
        ItemStack current = slot == null ? player.inventory.getItemStack() : slot.getStack();
        if (current == null) {
            set(slot, item);
            return;
        }
        RSKey key = RSKey.of(item);
        int limit = slot == null ? player.inventory.getInventoryStackLimit() : slot.getSlotStackLimit();
        if (key != null && key.sameItem(current)
            && current.stackSize <= Math.min(limit, key.limit()) - item.stackSize) {
            set(slot, key.item(current.stackSize + item.stackSize));
        } else give(item);
    }

    private static ItemStack remainder(ItemStack stack, int moved) {
        if (stack.stackSize <= moved) return null;
        ItemStack copy = stack.copy();
        copy.stackSize -= moved;
        return copy;
    }

    void putOne(RSKey key) {
        if (key == null || key.isFluid()) return;
        storeSlot(find(key), true);
    }

    private Slot find(RSKey key) {
        for (int i = menu.firstPlayer; i < menu.inventorySlots.size(); i++) {
            Slot slot = menu.getSlot(i);
            if (!context.locked(slot) && slot.canTakeStack(player) && key.sameItem(slot.getStack())) return slot;
        }
        return null;
    }

    void take(RSKey key, boolean inventory, boolean half, int request, boolean topUp) {
        if (key == null || key.isFluid() || !check(Permission.EXTRACT, true)) return;
        int limit = Math.min(key.limit(), player.inventory.getInventoryStackLimit());
        int count = GridAmounts.take(storage.get(key), limit, half, request);
        if (count <= 0) return;
        ItemStack cursor = player.inventory.getItemStack();
        if (!inventory && cursor != null) {
            if (!topUp || !key.sameItem(cursor)) return;
            count = Math.min(count, limit - cursor.stackSize);
        }
        if (count <= 0) return;
        ItemStack stack = key.item(count);
        if (!safe(stack)) return;
        if (inventory) count = deliver(stack, true);
        if (count <= 0) {
            menu.notice("inventory");
            return;
        }
        int moved = (int) storage.extract(key, count, Action.EXECUTE, actor);
        if (moved <= 0) return;
        if (inventory) give(key.item(moved));
        else returnTo(null, key.item(moved));
        check(Permission.EXTRACT, false);
    }

    private boolean safe(ItemStack stack) {
        if (RSContainer.fitsVanilla(stack)) return true;
        menu.notice("large");
        return false;
    }

    /** Merge existing stacks first, preserving metadata and tags. Count the same slots in both passes. */
    private int deliver(ItemStack stack, boolean simulate) {
        RSKey key = RSKey.of(stack);
        if (key == null) return 0;
        int limit = key.limit();
        int left = stack.stackSize;
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = menu.firstPlayer; i < menu.inventorySlots.size() && left > 0; i++) {
                Slot slot = menu.getSlot(i);
                if (context.locked(slot) || !slot.isItemValid(stack)) continue;
                ItemStack existing = slot.getStack();
                if (pass == 0 ? !key.sameItem(existing) : existing != null) continue;
                int count = existing == null ? 0 : existing.stackSize;
                int room = Math.min(slot.getSlotStackLimit(), limit) - count;
                if (room <= 0) continue;
                int moved = Math.min(room, left);
                if (!simulate) slot.putStack(key.item(count + moved));
                left -= moved;
            }
        }
        return stack.stackSize - left;
    }

    private void give(ItemStack stack) {
        int delivered = deliver(stack, false);
        if (delivered < stack.stackSize) {
            // A modded external inventory callback could have changed the player inventory since simulation.
            player.dropPlayerItemWithRandomChoice(remainder(stack, delivered), false);
        }
    }

    private void drain(ItemStack cursor, FluidStack fluid) {
        if (pending(player) != null) {
            menu.notice("remainder");
            return;
        }
        ItemStack empty = RSFluids.empty(cursor);
        RSKey key = RSKey.of(fluid);
        if (empty == null || key == null) {
            menu.notice("container");
            return;
        }
        if (!canExchange(cursor, empty)) return;
        if (storage.insert(key, fluid.amount, Action.SIMULATE, actor) != fluid.amount) {
            menu.notice("full");
            return;
        }
        RSKey original = RSKey.of(cursor);
        if (!reserve(null, original, 1)) return;
        int moved = 0;
        try {
            moved = (int) storage.insert(key, fluid.amount, Action.EXECUTE, actor);
        } finally {
            if (moved <= 0) returnTo(null, original.item(1));
        }
        if (moved <= 0) return;
        returnTo(null, empty);
        if (moved < fluid.amount) saveRemainder(key, fluid.amount - moved);
        check(Permission.INSERT, false);
    }

    void fill(RSKey key, boolean inventory, boolean carried) {
        if (key == null || !key.isFluid() || !check(Permission.EXTRACT, true)) return;
        if (pending(player) != null) {
            menu.notice("remainder");
            return;
        }
        ItemStack cursor = player.inventory.getItemStack();
        if (carried != (cursor != null)) return;
        ItemStack empty = cursor == null ? new ItemStack(Items.bucket) : cursor.copy();
        int available = (int) Math.min(Integer.MAX_VALUE, storage.get(key));
        ItemStack filled = available > 0 ? RSFluids.fill(empty, key.fluid(available)) : null;
        FluidStack content = RSFluids.contained(filled);
        if (!key.sameFluid(content)) {
            menu.notice("container");
            return;
        }
        if (!canExchange(empty, filled)) return;
        RSKey bucket = RSKey.of(empty);
        if (bucket == null) return;
        Slot slot = cursor == null ? find(bucket) : null;
        boolean fromStorage = cursor == null && slot == null;
        boolean replaceSlot = slot != null && slot.getStack().stackSize == 1 && inventory && slot.isItemValid(filled);
        if (cursor == null && inventory && !replaceSlot && deliver(filled, true) < 1) {
            menu.notice("inventory");
            return;
        }
        int amount = content.amount;
        if (storage.extract(key, amount, Action.SIMULATE, actor) != amount) {
            menu.notice("container");
            return;
        }
        if (fromStorage ? storage.extract(bucket, 1, Action.EXECUTE, actor) != 1 : !reserve(slot, bucket, 1)) {
            menu.notice("bucket");
            return;
        }
        int moved = 0;
        try {
            moved = (int) storage.extract(key, amount, Action.EXECUTE, actor);
        } finally {
            if (moved != amount) returnTo(slot, bucket.item(1));
        }
        if (moved != amount) {
            // Forge 1.7 has no transfer transactions. Never fabricate a full bucket after a short drain.
            if (moved > 0) {
                saveRemainder(key, moved);
                check(Permission.EXTRACT, false);
            }
            return;
        }
        if (cursor != null || !inventory) returnTo(null, filled);
        else if (replaceSlot) returnTo(slot, filled);
        else give(filled);
        check(Permission.EXTRACT, false);
    }

    private boolean canExchange(ItemStack input, ItemStack result) {
        if (!safe(result)) return false;
        if (input.stackSize == 1 || deliver(result, true) == 1) return true;
        menu.notice("inventory");
        return false;
    }

    private void exchange(ItemStack cursor, ItemStack replacement) {
        if (cursor.stackSize == 1) {
            player.inventory.setItemStack(replacement);
        } else {
            player.inventory.setItemStack(remainder(cursor, 1));
            give(replacement);
        }
    }

    // Only needed for third-party handlers that execute a different amount than simulated. The uncommitted
    // balance belongs to the player, persists through death/logout and is never silently sent to another network.
    static NBTTagCompound pending(EntityPlayer player) {
        NBTTagCompound data = player.getEntityData()
            .getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        return data.hasKey(PENDING_FLUID) ? data.getCompoundTag(PENDING_FLUID) : null;
    }

    private void saveRemainder(RSKey key, int amount) {
        NBTTagCompound data = player.getEntityData()
            .getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        if (amount > 0) {
            NBTTagCompound balance = key.write();
            balance.setInteger("amount", amount);
            data.setTag(PENDING_FLUID, balance);
            menu.notice("remainder");
        } else {
            data.removeTag(PENDING_FLUID);
        }
        player.getEntityData()
            .setTag(EntityPlayer.PERSISTED_NBT_TAG, data);
    }

    void recover() {
        NBTTagCompound pending = pending(player);
        RSKey key = RSKey.read(pending);
        if (key == null || !key.isFluid()) return;
        int amount = pending.getInteger("amount");
        if (amount <= 0) return;
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor != null) {
            ItemStack filled = RSFluids.fill(cursor, key.fluid(amount));
            FluidStack content = RSFluids.contained(filled);
            if (!key.sameFluid(content) || !canExchange(cursor, filled)) return;
            exchange(cursor, filled);
            saveRemainder(key, amount - content.amount);
        } else if (check(Permission.INSERT, true)) {
            int moved = (int) storage.insert(key, amount, Action.EXECUTE, actor);
            if (moved <= 0) {
                menu.notice("full");
                return;
            }
            saveRemainder(key, amount - moved);
            check(Permission.INSERT, false);
        }
    }
}
