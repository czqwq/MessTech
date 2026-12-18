package com.colossalchest2;

import java.util.BitSet;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

import tconstruct.api.IExtendedStackLimitProvider;

/**
 * A single station window. TiC sends the adjacent tile coordinates to the client, so the
 * view carries its member's position but is never installed in the world. Only the server
 * has a storage reference. Window properties supplement the ordinary stack packets.
 */
public final class StationInventory extends TileEntity implements IInventory, IExtendedStackLimitProvider {

    private final ChestTile member;
    private final CoreTile core;
    private final PortTile port;
    private final ItemStack[] stacks;
    private final int[] visible;
    private final DeepSlot[] snapshots;
    private final ItemStack[] types;
    private final int[] available;
    private final int[] space;
    private final BitSet corrections = new BitSet();
    private boolean clicking;
    private int lastState = Integer.MIN_VALUE;
    private int lastMode = Integer.MIN_VALUE;
    private final ItemStack[] lastFilters = new ItemStack[9];

    // TiC uses property zero. One signed short per quantity is more than a whole
    // crafting grid can consume. Keep the real long counters in ChestStorage.
    // S31 carries an unsigned byte property id. Keep both ranges below 256.
    private static final int COUNT = 1, SPACE = 109;

    public StationInventory(World world, int[] pos, int size) {
        this((ChestTile) null, (CoreTile) null, size);
        worldObj = world;
        xCoord = pos[0];
        yCoord = pos[1];
        zCoord = pos[2];
    }

    public StationInventory(ChestTile member, CoreTile core, int size) {
        this.member = member;
        this.core = core;
        port = member instanceof PortTile p ? p : null;
        if (member != null) {
            worldObj = member.getWorldObj();
            xCoord = member.xCoord;
            yCoord = member.yCoord;
            zCoord = member.zCoord;
        }
        stacks = new ItemStack[size];
        visible = new int[size];
        snapshots = new DeepSlot[size];
        types = new ItemStack[size];
        available = new int[size];
        space = new int[size];
    }

    private boolean connected() {
        return !member.isInvalid() && core.isFormed()
            && core.getSlotCount() == stacks.length
            && member.core() == core
            && (worldObj == null || worldObj.blockExists(xCoord, yCoord, zCoord)
                && worldObj.getTileEntity(xCoord, yCoord, zCoord) == member);
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return player.worldObj == worldObj && getDistanceFrom(player.posX, player.posY, player.posZ) <= 64
            && (core == null || connected());
    }

    @Override
    public int getSizeInventory() {
        return stacks.length;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        if (core == null) return stacks[slot];
        if (!connected()) return null;
        ChestStorage storage = core.storage;
        DeepSlot current = storage.getSlot(slot);
        ItemStack type = port == null ? storage.getExtractionType(slot)
            : port.mode == 1 ? null : port.output(storage, slot);
        if (snapshots[slot] != current || !Stacks.same(type, types[slot])) {
            snapshots[slot] = current;
            // Cache the extraction type even if the packet check hides the stack.
            types[slot] = type;
            int count = type == null ? 0 : (int) Math.min(type.getMaxStackSize(), storage.getAvailable(slot, type));
            if (count > 0 && type.hasTagCompound() && !PackedCores.fitsPacket(type.getTagCompound())) count = 0;
            visible[slot] = count;
            stacks[slot] = Stacks.copy(type, count);
        }
        return stacks[slot];
    }

    private int room(int slot, ItemStack stack) {
        if (stack == null || port != null && port.mode == 2) return 0;
        if (core == null) {
            if (stacks[slot] == null) return stack.getMaxStackSize();
            return Stacks.same(stacks[slot], stack) ? Math.min(stack.getMaxStackSize(), space[slot]) : 0;
        }
        if (!connected()) return 0;
        ItemStack shown = getStackInSlot(slot);
        if (shown != null && !Stacks.same(shown, stack)) return 0;
        int room = port != null && !port.allowed(core.storage, stack) ? 0
            : (int) core.storage.insert(slot, stack, stack.getMaxStackSize(), true);
        if (clicking && shown == null && room < stack.getMaxStackSize()) corrections.set(slot);
        return room;
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return room(slot, stack) > 0;
    }

    @Override
    public int getExtendedStackLimit(int slot, ItemStack stack) {
        // TiC's refill path only consults this limit, even for filtered/output-only slots.
        int space = room(slot, stack);
        if (space == 0) return 0;
        return (stacks[slot] == null ? 0 : stacks[slot].stackSize) + space;
    }

    @Override
    public ItemStack decrStackSize(int slot, int amount) {
        ItemStack shown = getStackInSlot(slot);
        if (shown == null || amount <= 0) return null;
        int count = Math.min(amount, shown.stackSize);
        if (core == null) {
            ItemStack taken = Stacks.copy(shown, count);
            predict(slot, shown, -count);
            return taken;
        }
        return Stacks.copy(shown, (int) core.storage.extract(slot, shown, count, false));
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (core == null) {
            int count = stack == null ? 0 : stack.stackSize;
            if (clicking) {
                predict(slot, stack == null ? stacks[slot] : stack, count - visible[slot]);
            } else {
                stacks[slot] = stack;
                visible[slot] = count;
                available[slot] = count;
            }
            return;
        }
        if (!connected()) return;
        ItemStack shown = getStackInSlot(slot);
        if (shown != null && stack != null && !Stacks.same(shown, stack)) return;
        int delta = (stack == null ? 0 : stack.stackSize) - visible[slot];
        if (delta > 0 && room(slot, stack) >= delta) core.storage.insert(slot, stack, delta, false);
        if (delta < 0 && shown != null) core.storage.extract(slot, shown, -delta, false);
        if (clicking && delta > 0 && shown == null) corrections.set(slot);
        snapshots[slot] = null;
    }

    @Override
    public void markDirty() {
        // Shift-click and recipe refill mutate the returned ItemStack in place, then only
        // call Slot.onSlotChanged. Commit the difference once, preserving the hidden count.
        if (core == null ? !clicking : !connected()) return;
        for (int i = 0; i < stacks.length; i++) {
            if (stacks[i] != null && stacks[i].stackSize != visible[i]
                && (core == null || snapshots[i] == core.storage.getSlot(i))) setInventorySlotContents(i, stacks[i]);
        }
    }

    private void predict(int slot, ItemStack type, int delta) {
        if (type == null) return;
        if (available[slot] != Short.MAX_VALUE)
            available[slot] = Math.max(0, Math.min(Short.MAX_VALUE, available[slot] + delta));
        if (space[slot] != Short.MAX_VALUE) space[slot] = Math.max(0, Math.min(Short.MAX_VALUE, space[slot] - delta));
        visible[slot] = Math.min(type.getMaxStackSize(), available[slot]);
        stacks[slot] = Stacks.copy(type, visible[slot]);
    }

    public int available(int slot) {
        return available[slot];
    }

    public int space(int slot) {
        return space[slot];
    }

    public void receive(int id, int value) {
        if (core != null || value < 0) return;
        if (id >= COUNT && id < COUNT + stacks.length) {
            int slot = id - COUNT;
            available[slot] = value;
            if (stacks[slot] != null) {
                visible[slot] = Math.min(stacks[slot].getMaxStackSize(), value);
                stacks[slot].stackSize = visible[slot];
                if (visible[slot] == 0) stacks[slot] = null;
            }
        }
        if (id >= SPACE && id < SPACE + stacks.length) space[id - SPACE] = value;
    }

    public void beginClick() {
        clicking = true;
    }

    public void endClick() {
        clicking = false;
        corrections.clear();
    }

    public void correct(int slot) {
        corrections.set(slot);
    }

    public void sync(Container window, EntityPlayerMP player) {
        if (core == null || !connected()) return;
        boolean changed = lastState != core.storage.getState() || lastMode != (port == null ? -1 : port.mode);
        if (port != null) {
            for (int i = 0; i < lastFilters.length; i++) {
                if (!Stacks.same(lastFilters[i], port.filters[i])) changed = true;
                lastFilters[i] = Stacks.one(port.filters[i]);
            }
        }
        if (!changed && corrections.isEmpty()) return;
        for (int i = 0; i < stacks.length; i++) {
            ItemStack shown = getStackInSlot(i);
            ItemStack type = shown == null ? types[i] : shown;
            int count = type == null ? 0 : (int) Math.min(Short.MAX_VALUE, core.storage.getAvailable(i, type));
            int room = type == null || port != null && (port.mode == 2 || !port.allowed(core.storage, type)) ? 0
                : (int) core.storage.insert(i, type, Short.MAX_VALUE, true);
            room = Math.min(Short.MAX_VALUE, room);
            boolean correct = corrections.get(i);
            if (correct) player.sendSlotContents(window, StationTransfers.SIDE + i, shown);
            if (correct || count != available[i]) player.sendProgressBarUpdate(window, COUNT + i, count);
            if (correct || room != space[i]) player.sendProgressBarUpdate(window, SPACE + i, room);
            available[i] = count;
            space[i] = room;
        }
        lastState = core.storage.getState();
        lastMode = port == null ? -1 : port.mode;
    }

    @Override
    public String getInventoryName() {
        return "container.colossalchests2.chest";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    @Override
    public int getInventoryStackLimit() {
        return 64;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int slot) {
        return null;
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}
}
