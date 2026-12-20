/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import li.cil.oc2.block.ComputerTile;

/** Hardware is changed via the owner's inventory screen. It is not exposed as an automation inventory. */
final class HardwareInventory implements IInventory {

    private final MachineHost host;
    private final ItemStack[] parts;

    HardwareInventory(MachineHost host) {
        this.host = host;
        parts = new ItemStack[host.robot() ? 12 : 14];
    }

    @Override
    public int getSizeInventory() {
        return parts.length;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return parts[slot];
    }

    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    @Override
    public String getInventoryName() {
        return host.robot() ? "item.oc2.robot.name" : "tile.oc2.computer.name";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return host.canUse(player);
    }

    @Override
    public void openInventory() {}

    @Override
    public void closeInventory() {}

    @Override
    public void markDirty() {
        host.changed();
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return Content.accepts(host.robot(), slot, stack);
    }

    @Override
    public ItemStack decrStackSize(int slot, int count) {
        if (count < 1) return null;
        ItemStack old = parts[slot];
        if (old != null) setInventorySlotContents(slot, null);
        return old;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int slot) {
        return decrStackSize(slot, 1);
    }

    @Override
    public void setInventorySlotContents(int slot, ItemStack stack) {
        if (stack == parts[slot]) return;
        boolean server = host.world() != null && !host.world().isRemote;
        // Flush the old device before clearing its slot so a moved disk always carries the latest reference.
        if (server) {
            if (slot >= 10 && parts[slot] != null && host instanceof ComputerTile computer) computer.saveOCDevices();
            host.machine()
                .hardwareChanged();
        }
        parts[slot] = stack;
        if (stack != null && stack.stackSize > 1) stack.stackSize = 1;
        if (server) host.state()
            .hardwareChanged();
    }

    void read(NBTTagCompound tag) {
        java.util.Arrays.fill(parts, null);
        NBTTagList list = tag.getTagList("Hardware", 10);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot >= parts.length) continue;
            ItemStack stack = ItemStack.loadItemStackFromNBT(entry);
            if (stack == null || stack.stackSize < 1 || !isItemValidForSlot(slot, stack)) continue;
            stack.stackSize = 1;
            parts[slot] = stack;
        }
    }

    void write(NBTTagCompound tag) {
        write(tag, parts);
    }

    static void write(NBTTagCompound tag, ItemStack[] parts) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < parts.length; ++i) {
            if (parts[i] == null) continue;
            NBTTagCompound entry = parts[i].writeToNBT(new NBTTagCompound());
            entry.setByte("Slot", (byte) i);
            list.appendTag(entry);
        }
        if (list.tagCount() > 0) tag.setTag("Hardware", list);
        else tag.removeTag("Hardware");
    }
}
