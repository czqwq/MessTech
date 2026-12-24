package com.refinedmods.refinedstorage.legacy.matrix;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCraftResult;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

/** Server side of the crafting grid. Only the nine input slots are real inventory. */
final class ManualCrafting {

    private static final Container SILENT = new Container() {

        @Override
        public boolean canInteractWith(EntityPlayer player) {
            return false;
        }

        @Override
        public void onCraftMatrixChanged(IInventory matrix) {}
    };

    private final RSContext context;
    private final RSNode node;
    private final EntityPlayer player;
    private final RSPlayerActor actor;
    private final ItemStack[] seen = new ItemStack[MatrixDraft.CRAFT];

    ManualCrafting(RSContext context) {
        this.context = context;
        this.node = context.node;
        this.player = context.player;
        this.actor = RSPlayerActor.of(player);
    }

    boolean changed() {
        boolean changed = false;
        for (int i = 0; i < seen.length; i++) {
            ItemStack now = node.getStackInSlot(i);
            if (!ItemStack.areItemStacksEqual(seen[i], now)) {
                seen[i] = ItemStack.copyItemStack(now);
                changed = true;
            }
        }
        return changed;
    }

    ItemStack result() {
        // Several 1.7 recipes inspect or damage the passed-in stacks when deriving the result.
        InventoryCrafting copy = new InventoryCrafting(SILENT, 3, 3);
        boolean empty = true;
        for (int i = 0; i < seen.length; i++) {
            ItemStack stack = node.getStackInSlot(i);
            if (stack == null) continue;
            if (stack.stackSize <= 0) return null;
            copy.setInventorySlotContents(i, stack.copy());
            empty = false;
        }
        if (empty) return null;
        try {
            ItemStack result = CraftingManager.getInstance()
                .findMatchingRecipe(copy, player.worldObj);
            if (result == null || result.getItem() == null
                || result.stackSize <= 0
                || result.stackSize > Math.min(64, result.getMaxStackSize())) return null;
            return RSContainer.fitsVanilla(result) ? result.copy() : null;
        } catch (RuntimeException problem) {
            RefinedStorage.LOG
                .debug("Cannot evaluate grid recipe at {}, {}, {}", node.xCoord, node.yCoord, node.zCoord, problem);
            return null;
        }
    }

    void take(ItemStack shown, boolean quick) {
        if (shown == null || !context.allows(Permission.CRAFT) || !context.allows(Permission.EXTRACT)) return;
        int budget = quick ? Math.min(64, shown.getMaxStackSize()) : shown.stackSize;
        InventoryCrafting matrix = new LiveMatrix(node);
        InventoryCraftResult output = new InventoryCraftResult();
        SlotCrafting slot = new SlotCrafting(player, matrix, output, 0, 0, 0);
        while (budget >= shown.stackSize && context.valid()
            && context.allows(Permission.CRAFT)
            && context.allows(Permission.EXTRACT)) {
            ItemStack ready = result();
            if (ready == null || !ready.isItemEqual(shown)
                || ready.stackSize != shown.stackSize
                || quick && !ItemStack.areItemStackTagsEqual(ready, shown)) break;
            if (quick ? !fitsQuick(ready) : !fitsCursor(ready)) break;

            // Let Forge own consumption, container items, damaged tools, crafting events and stats.
            // There is no client result slot for vanilla double-click or hotbar swaps to extract from.
            RSKey[] refill = refillable();
            output.setInventorySlotContents(0, ready);
            ItemStack made = slot.decrStackSize(ready.stackSize);
            slot.onPickupFromSlot(player, made);
            budget -= shown.stackSize;
            if (made != null && made.stackSize > 0) deliver(made, quick);
            RootStorage storage = context.storage();
            if (storage == null || !context.allows(Permission.EXTRACT)) continue;
            for (int i = 0; i < refill.length; i++) {
                if (refill[i] != null && node.getStackInSlot(i) == null) pull(storage, i, refill[i], 1, false);
            }
        }
    }

    private RSKey[] refillable() {
        RSKey[] refill = new RSKey[seen.length];
        for (int i = 0; i < seen.length; i++) {
            ItemStack stack = node.getStackInSlot(i);
            // If Forge returns a damaged tool or bucket to the grid, the occupied-slot check skips it.
            // If Forge put a container in the player's inventory, refill the now empty input as usual.
            if (stack != null && stack.stackSize == 1) refill[i] = RSKey.of(stack);
        }
        return refill;
    }

    private boolean fitsCursor(ItemStack result) {
        ItemStack cursor = player.inventory.getItemStack();
        return cursor == null
            || same(cursor, result) && result.stackSize <= Math.min(64, result.getMaxStackSize()) - cursor.stackSize;
    }

    private boolean fitsQuick(ItemStack result) {
        int remaining = result.stackSize - offerInventory(result, false);
        if (remaining == 0) return true;
        if (!context.allows(Permission.INSERT)) return false;
        RootStorage storage = context.storage();
        RSKey key = RSKey.of(result);
        return storage != null && key != null && storage.insert(key, remaining, Action.SIMULATE, actor) == remaining;
    }

    private void deliver(ItemStack result, boolean quick) {
        // Events can change the crafted item or fill a backpack slot with a by-product.
        if (!quick && fitsCursor(result)) {
            ItemStack cursor = player.inventory.getItemStack();
            if (cursor == null) player.inventory.setItemStack(result);
            else cursor.stackSize += result.stackSize;
            return;
        }
        result.stackSize -= offerInventory(result, true);
        RootStorage storage = context.storage();
        if (result.stackSize > 0 && storage != null && context.allows(Permission.INSERT)) {
            result.stackSize -= store(storage, result);
        }
        if (result.stackSize > 0) player.dropPlayerItemWithRandomChoice(result, false);
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    // InventoryPlayer.addItemStackToInventory can discard the remainder in creative mode.
    private int offerInventory(ItemStack item, boolean execute) {
        InventoryPlayer inventory = player.inventory;
        int limit = Math.min(item.getMaxStackSize(), inventory.getInventoryStackLimit());
        int remaining = item.stackSize;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < inventory.mainInventory.length && remaining > 0; i++) {
                ItemStack here = inventory.mainInventory[i];
                if (pass == 0 ? here == null || !same(item, here) : here != null) continue;
                int moved = Math.min(remaining, limit - (here == null ? 0 : here.stackSize));
                if (moved <= 0) continue;
                remaining -= moved;
                if (!execute) continue;
                if (here == null) {
                    here = item.copy();
                    here.stackSize = moved;
                    inventory.setInventorySlotContents(i, here);
                } else {
                    here.stackSize += moved;
                }
                inventory.markDirty();
            }
        }
        return item.stackSize - remaining;
    }

    private int store(RootStorage storage, ItemStack stack) {
        RSKey key = RSKey.of(stack);
        return key == null || stack.stackSize <= 0 ? 0
            : (int) storage.insert(key, stack.stackSize, Action.EXECUTE, actor);
    }

    /** Keep unaccepted amounts in the original slot, including on a full disk or full backpack. */
    void clear(boolean intoPlayer) {
        if (!context.allows(Permission.EXTRACT) || !intoPlayer && !context.allows(Permission.INSERT)) return;
        RootStorage storage = context.storage();
        if (!intoPlayer && storage == null) return;
        for (int i = 0; i < seen.length; i++) {
            if (!context.valid()) return;
            ItemStack stack = node.getStackInSlot(i);
            if (stack == null) continue;
            int sent = intoPlayer ? offerInventory(stack, true) : store(storage, stack);
            if (sent > 0) node.decrStackSize(i, sent);
        }
    }

    /** Move only incompatible inputs out. Valid ingredients already in place survive a repeated NEI transfer. */
    void fill(IngredientPlan selection) {
        if (!context.allows(Permission.EXTRACT) || !context.allows(Permission.INSERT)) return;
        RSKey[] wanted = selection.keys();
        int amount = selection.amount();
        boolean any = false;
        for (RSKey key : wanted) if (key != null) any = true;
        if (!any) return;
        RootStorage storage = context.storage();
        ItemStack[] arranged = new ItemStack[seen.length];
        for (int i = 0; i < seen.length; i++) arranged[i] = node.getStackInSlot(i);
        selection.arrange(arranged);
        for (int i = 0; i < seen.length; i++) {
            if (arranged[i] != node.getStackInSlot(i)) node.setInventorySlotContents(i, arranged[i]);
        }
        for (int i = 0; i < seen.length; i++) {
            if (!context.valid()) return;
            ItemStack stack = node.getStackInSlot(i);
            if (stack == null || wanted[i] != null && wanted[i].sameItem(stack)) continue;
            int sent = storage == null ? 0 : store(storage, stack);
            if (sent > 0) node.decrStackSize(i, sent);
            stack = node.getStackInSlot(i);
            if (stack != null) {
                sent = offerInventory(stack, true);
                if (sent > 0) node.decrStackSize(i, sent);
                if (node.getStackInSlot(i) != null) return;
            }
        }
        for (int i = 0; i < seen.length; i++) {
            if (wanted[i] == null) continue;
            ItemStack existing = node.getStackInSlot(i);
            int limit = Math.min(node.slotLimit(i), wanted[i].limit());
            int need = Math.min(amount, limit) - (existing == null ? 0 : existing.stackSize);
            // Evacuating a displaced stack may have freed a cell where a repeated ingredient belongs.
            for (int j = 0; j < seen.length && need > 0; j++) {
                if (i == j || !wanted[i].equals(wanted[j])) continue;
                ItemStack source = node.getStackInSlot(j);
                if (source == null || source.stackSize <= amount || !wanted[i].sameItem(source)) continue;
                int moved = Math.min(source.stackSize - amount, need);
                node.decrStackSize(j, moved);
                node.setInventorySlotContents(i, wanted[i].item((existing == null ? 0 : existing.stackSize) + moved));
                existing = node.getStackInSlot(i);
                need -= moved;
            }
            if (need > 0) pull(storage, i, wanted[i], need, true);
        }
    }

    private void pull(RootStorage storage, int index, RSKey key, int requested, boolean fromPlayer) {
        if (!context.valid() || !context.allows(Permission.EXTRACT) || !RSContainer.fitsVanilla(key.item(requested)))
            return;
        int collected = storage == null ? 0 : (int) storage.extract(key, requested, Action.EXECUTE, actor);
        if (!context.valid()) {
            if (collected > 0) deliver(key.item(collected), true);
            return;
        }
        if (fromPlayer && collected < requested) {
            for (int i = 0; i < player.inventory.mainInventory.length && collected < requested; i++) {
                ItemStack stack = player.inventory.mainInventory[i];
                if (!key.sameItem(stack)) continue;
                ItemStack moved = player.inventory.decrStackSize(i, requested - collected);
                if (moved != null) collected += moved.stackSize;
            }
            player.inventory.markDirty();
        }
        if (collected <= 0) return;
        ItemStack existing = node.getStackInSlot(index);
        if (existing != null && (!key.sameItem(existing)
            || existing.stackSize > Math.min(node.slotLimit(index), key.limit()) - collected)) {
            deliver(key.item(collected), true);
            return;
        }
        node.setInventorySlotContents(index, key.item(collected + (existing == null ? 0 : existing.stackSize)));
    }

    /** Expose the tile's slots directly to SlotCrafting without copying stale input back after callbacks. */
    private static final class LiveMatrix extends InventoryCrafting {

        private final RSNode node;

        LiveMatrix(RSNode node) {
            super(SILENT, 3, 3);
            this.node = node;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot >= 0 && slot < getSizeInventory() ? node.getStackInSlot(slot) : null;
        }

        @Override
        public ItemStack decrStackSize(int slot, int amount) {
            // Forge's SlotCrafting keeps the original reference for getContainerItem after decrementing.
            // Detach the rest so a mod's container hook can only mutate the units actually consumed.
            ItemStack source = getStackInSlot(slot);
            if (amount > 0 && source != null && source.stackSize > amount) {
                node.setInventorySlotContents(slot, source.splitStack(source.stackSize - amount));
                return source;
            }
            return node.decrStackSize(slot, amount);
        }

        @Override
        public void setInventorySlotContents(int slot, ItemStack stack) {
            node.setInventorySlotContents(slot, stack);
        }

        @Override
        public void markDirty() {
            node.markDirty();
        }
    }
}
