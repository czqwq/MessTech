package com.refinedmods.refinedstorage.legacy.menu;

import java.io.IOException;
import java.util.BitSet;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.legacy.RefinedStorage;

/** Shared 1.7.10 slot policy and message binding for all Refined Storage terminals. */
public abstract class RSContainer extends Container {

    private static final String PERMISSIONS = "_access";

    public final RSContext context;
    private final MenuPackets.Inbox inbox = new MenuPackets.Inbox();
    private final BitSet dragSlots = new BitSet();
    private int sequence;
    private int sentPermissions = -1;

    protected RSContainer(RSContext context) {
        this.context = context;
    }

    /** Invoked on the server thread after window, session and interaction checks. Validate each action's arguments. */
    public abstract void action(EntityPlayer player, String action, NBTTagCompound payload);

    /** Invoked on the client thread on this container only. */
    public abstract void receive(String action, NBTTagCompound payload);

    public void send(String action) {
        send(action, new NBTTagCompound());
    }

    public void send(String action, NBTTagCompound payload) {
        if (windowId <= 0 || context.player.openContainer != this || !context.valid()) return;
        MenuPackets.send(this, ++sequence, action, payload);
    }

    public static int encodedSize(NBTTagCompound payload) {
        return MenuNbt.size(payload);
    }

    /** Vanilla S2F and S30 carry each compressed item tag with a signed short length. */
    public static boolean fitsVanilla(ItemStack stack) {
        return fitsVanilla(stack, Short.MAX_VALUE);
    }

    static boolean fitsVanilla(ItemStack stack, int maxCompressedBytes) {
        if (stack == null || !stack.hasTagCompound()) return true;
        if (encodedSize(stack.getTagCompound()) > MenuNbt.UPDATE_LIMIT) return false;
        try {
            return CompressedStreamTools.compress(stack.getTagCompound()).length <= maxCompressedBytes;
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    final void accept(MenuPackets.Frame frame, EntityPlayer player) {
        if (player != context.player || player.openContainer != this
            || frame.session != context.session
            || frame.window != windowId
            || !canInteractWith(player)
            || (!player.worldObj.isRemote && !isPlayerNotUsingContainer(player))) return;
        NBTTagCompound payload = inbox.accept(frame, player);
        if (payload == null) return;
        try {
            if (player.worldObj.isRemote) {
                if (PERMISSIONS.equals(frame.action)) context.permissions(payload.getInteger("mask"));
                else receive(frame.action, payload);
            } else if (player instanceof EntityPlayerMP server) {
                action(player, frame.action, payload);
                if (player.openContainer == this && context.valid()) {
                    // Unlike C0E, a custom message has no vanilla transaction to synchronize the cursor.
                    context.saveDisk();
                    super.detectAndSendChanges();
                    server.updateHeldItem();
                }
            }
        } catch (RuntimeException invalid) {
            RefinedStorage.LOG.warn("Closing Refined Storage menu after failed action {}", frame.action, invalid);
            player.closeScreen();
        }
    }

    protected void addPlayerSlots(int x, int y) {
        boolean hidden = x < 0 && y < 0;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addPlayerSlot(9 + row * 9 + column, x + column * 18, y + row * 18, hidden);
            }
        }
        for (int column = 0; column < 9; column++) addPlayerSlot(column, x + column * 18, y + 58, hidden);
    }

    private void addPlayerSlot(int index, int x, int y, boolean disabled) {
        if (!disabled && context.slot != index) {
            addSlotToContainer(new Slot(context.player.inventory, index, x, y));
            return;
        }
        addSlotToContainer(new Slot(context.player.inventory, index, x, y) {

            @Override
            public boolean isItemValid(ItemStack stack) {
                return false;
            }

            @Override
            public boolean canTakeStack(EntityPlayer player) {
                return false;
            }
        });
    }

    /** NetHandlerPlayServer expects the selected slot to exist even in screens without a player inventory. */
    final void ensureHotbar() {
        for (int index = 0; index < 9; index++) {
            if (getSlotFromInventory(context.player.inventory, index) == null) {
                addPlayerSlot(index, -10000, -10000, true);
            }
        }
    }

    @Override
    public void addCraftingToCrafters(ICrafting crafter) {
        if (crafter == context.player) context.begin();
        super.addCraftingToCrafters(crafter);
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return player == context.player && context.valid();
    }

    @Override
    public void detectAndSendChanges() {
        if (!context.valid()) return;
        if (!context.player.worldObj.isRemote && windowId > 0) {
            context.saveDisk();
            int mask = context.permissions();
            if (mask != sentPermissions) {
                NBTTagCompound info = new NBTTagCompound();
                info.setInteger("mask", mask);
                send(PERMISSIONS, info);
                sentPermissions = mask;
            }
        }
        // NetHandlerPlayServer suppresses S2F while it is copying the held stack or confirming a click.
        // Keep the last actually transmitted snapshot until the next unsuppressed pass.
        if (context.player instanceof EntityPlayerMP server && server.isChangingQuantityOnly) return;
        super.detectAndSendChanges();
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        if (player != context.player) return;
        try {
            context.close();
        } finally {
            super.onContainerClosed(player);
        }
    }

    @Override
    public boolean canDragIntoSlot(Slot slot) {
        return !context.locked(slot) && super.canDragIntoSlot(slot);
    }

    @Override
    public boolean func_94530_a(ItemStack stack, Slot slot) {
        return !context.locked(slot) && super.func_94530_a(stack, slot);
    }

    @Override
    public ItemStack slotClick(int index, int button, int mode, EntityPlayer player) {
        if (mode != 5 || button == 0 || button == 4) dragSlots.clear();
        if (!canInteractWith(player) || player.openContainer != this) {
            func_94533_d();
            return null;
        }
        if (!allowedClick(index, button, mode)) {
            func_94533_d();
            if (mode == 2 && player instanceof EntityPlayerMP server
                && button >= 0
                && button < 9
                && index >= 0
                && index < inventorySlots.size()
                && getSlot(index).inventory == context.node) {
                server.sendSlotContents(this, index, getSlot(index).getStack());
                syncHotbar(server, button);
            }
            return null;
        }
        if (mode == 5 && index >= 0 && getSlot(index).inventory == context.node && !player.worldObj.isRemote) {
            dragSlots.set(index);
        }
        ItemStack result = super.slotClick(index, button, mode, player);
        if (player instanceof EntityPlayerMP server && player.openContainer == this && context.valid()) {
            context.saveDisk();
            // The vanilla handler suppresses slot deltas during its own post-click update. Flush now, including
            // any disk identity, battery or pattern changes which the client's slot prediction cannot reproduce.
            super.detectAndSendChanges();
            if (mode == 5 && index == -999 && !dragSlots.isEmpty()) {
                // Vanilla ends a drag on -999 and returns null even when permissions or slot limits rejected
                // part of it. Correct the client's predictions, including slots which never changed on the server.
                for (int i = dragSlots.nextSetBit(0); i >= 0; i = dragSlots.nextSetBit(i + 1)) {
                    server.sendSlotContents(this, i, getSlot(i).getStack());
                }
                dragSlots.clear();
                server.updateHeldItem();
            } else if (mode != 5 && index >= 0 && getSlot(index).inventory == context.node) {
                server.sendSlotContents(this, index, getSlot(index).getStack());
                if (mode == 2) syncHotbar(server, button);
                server.updateHeldItem();
            } else if (mode == 6) {
                // A double-click in the player inventory can collect items from a device slot.
                server.updateHeldItem();
            }
        }
        return result;
    }

    private void syncHotbar(EntityPlayerMP player, int button) {
        Slot hotbar = getSlotFromInventory(player.inventory, button);
        if (hotbar != null) player.sendSlotContents(this, hotbar.slotNumber, hotbar.getStack());
    }

    private boolean allowedClick(int index, int button, int mode) {
        if (index == -999) {
            return (mode == 0 && (button == 0 || button == 1))
                || (mode == 5 && (button == 0 || button == 2 || button == 4 || button == 6));
        }
        if (index < 0 || index >= inventorySlots.size()) return false;
        Slot target = getSlot(index);
        if (context.locked(target)) return false;
        return switch (mode) {
            case 0, 1, 4, 6 -> button == 0 || button == 1;
            case 2 -> {
                if (button < 0 || button >= 9 || button == context.slot) yield false;
                ItemStack hotbar = context.player.inventory.getStackInSlot(button);
                yield allowsHotbarTransfer(target, hotbar, target.inventory == context.player.inventory);
            }
            case 3 -> button == 2 && target.inventory == context.player.inventory
                && target.canTakeStack(context.player);
            case 5 -> button == 1 || button == 5;
            default -> false;
        };
    }

    static boolean allowsHotbarTransfer(Slot target, ItemStack hotbar, boolean playerSlot) {
        if (hotbar == null) return true;
        // 1.7.10 moves the old hotbar stack to a spare player slot when extracting from an occupied
        // non-player slot. Only empty slots and actual player swaps receive the whole stack unchecked.
        if (!playerSlot && target.getHasStack()) return true;
        return hotbar.stackSize > 0
            && hotbar.stackSize <= Math.min(hotbar.getMaxStackSize(), target.getSlotStackLimit());
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (!canInteractWith(player) || index < 0 || index >= inventorySlots.size()) return null;
        Slot from = getSlot(index);
        if (context.locked(from) || !from.canTakeStack(player) || !from.getHasStack()) return null;
        ItemStack stack = from.getStack();
        ItemStack before = stack.copy();
        boolean toPlayer = from.inventory != player.inventory;
        // Container.mergeItemStack ignores per-slot validators and limits on this version.
        for (int pass = 0; pass < 2 && stack.stackSize > 0; pass++) {
            for (int i = 0; i < inventorySlots.size() && stack.stackSize > 0; i++) {
                Slot to = getSlot(toPlayer ? inventorySlots.size() - i - 1 : i);
                if ((to.inventory == player.inventory) != toPlayer || context.locked(to)) continue;
                ItemStack present = to.getStack();
                if ((present == null) != (pass == 1) || !to.isItemValid(stack)) continue;
                if (present != null
                    && (!present.isItemEqual(stack) || !ItemStack.areItemStackTagsEqual(present, stack))) {
                    continue;
                }
                int occupied = present == null ? 0 : present.stackSize;
                int room = Math.min(stack.getMaxStackSize(), to.getSlotStackLimit()) - occupied;
                if (room <= 0) continue;
                ItemStack moved = stack.splitStack(Math.min(stack.stackSize, room));
                moved.stackSize += occupied;
                to.putStack(moved);
            }
        }
        if (stack.stackSize == before.stackSize) return null;
        if (stack.stackSize <= 0) from.putStack(null);
        else from.onSlotChanged();
        from.onPickupFromSlot(player, stack);
        context.saveDisk();
        return before;
    }

    @Override
    protected void retrySlotClick(int index, int button, boolean retry, EntityPlayer player) {
        // transferStackInSlot already tries all eligible destinations. Never recurse on full or partial moves.
    }
}
