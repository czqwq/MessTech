/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidTank;

import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.recipe.Recipes;

/** Portable state excludes the old owner's identity, active VM, terminal history and pending commands. */
final class RobotInventory extends InventoryBasic {

    private static final int CARGO_SLOTS = 12;
    private static final int HARDWARE_SLOTS = 12;
    private static final String ROBOT = "Robot";
    private static final String CARGO = "Cargo";
    private static final String HARDWARE = "Hardware";
    private static final String ENERGY = "Energy";
    private static final String TANK = "Tank";

    final FluidTank tank = new FluidTank(12 * FluidContainerRegistry.BUCKET_VOLUME);
    private final RobotEntity robot;

    RobotInventory(RobotEntity robot) {
        super("item.oc2.robot.name", false, CARGO_SLOTS);
        this.robot = robot;
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        return robot.canUse(player);
    }

    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        return index >= 0 && index < CARGO_SLOTS && stack != null && !"robot".equals(Content.id(stack));
    }

    @Override
    public void markDirty() {
        super.markDirty();
        robot.changed();
    }

    void write(NBTTagCompound tag) {
        tag.setTag(CARGO, serialize(this));
        tag.setTag(TANK, tank.writeToNBT(new NBTTagCompound()));
    }

    void read(NBTTagCompound tag) {
        ItemStack[] contents = contents(tag, CARGO, CARGO_SLOTS);
        for (int i = 0; i < contents.length; i++) setInventorySlotContents(i, contents[i]);
        tank.readFromNBT(tag.getCompoundTag(TANK));
        if (tank.getFluidAmount() <= 0) tank.setFluid(null);
        else if (tank.getFluidAmount() > tank.getCapacity()) tank.getFluid().amount = tank.getCapacity();
    }

    ItemStack pack(String name) {
        for (int i = 0; i < getSizeInventory(); i++) {
            ItemStack stack = getStackInSlot(i);
            if (stack != null && !validCargo(i, stack)) return null;
        }
        ItemStack item = Content.stack("robot");
        if (!name.isEmpty()) item.setStackDisplayName(name);
        NBTTagCompound tag = writable(item);
        write(tag);
        robot.state()
            .writePortable(tag);
        // ItemStack.writeToNBT and FluidStack.writeToNBT keep live references to their nested tags.
        return Content.fitsPacket(item) ? item.copy() : null;
    }

    boolean unpack(ItemStack item) {
        if (!validRoot(item) || !Content.fitsPacket(item)) return false;
        // A creative player keeps the original packed item. Disk and tank tags must belong to this robot only.
        NBTTagCompound tag = (NBTTagCompound) readable(item).copy();
        // Reject unrecognized slots or unavailable items before consuming a packed robot.
        if (!valid(tag, HARDWARE, HARDWARE_SLOTS, true) || !valid(tag, CARGO, CARGO_SLOTS, false)
            || !validTank(tag, tank.getCapacity())) return false;
        robot.state()
            .readPortable(tag);
        read(tag);
        return true;
    }

    static boolean validTank(NBTTagCompound tag, int capacity) {
        if (!tag.hasKey(TANK)) return true;
        if (!tag.hasKey(TANK, 10)) return false;
        NBTTagCompound fluid = tag.getCompoundTag(TANK);
        if (fluid.hasKey("Empty")) return !fluid.hasKey("FluidName") && !fluid.hasKey("Amount") && !fluid.hasKey("Tag");
        return fluid.hasKey("FluidName", 8) && fluid.hasKey("Amount", 3)
            && (!fluid.hasKey("Tag") || fluid.hasKey("Tag", 10))
            && fluid.getInteger("Amount") > 0
            && fluid.getInteger("Amount") <= capacity
            && FluidRegistry.getFluid(fluid.getString("FluidName")) != null;
    }

    private boolean validCargo(int slot, ItemStack stack) {
        return stack.getItem() != null && isItemValidForSlot(slot, stack)
            && stack.stackSize > 0
            && stack.stackSize <= Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
    }

    private boolean valid(NBTTagCompound tag, String key, int size, boolean hardware) {
        if (!tag.hasKey(key)) return true;
        if (!(tag.getTag(key) instanceof NBTTagList entries) || !validSlots(entries, size)) return false;
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            int slot = entry.getByte("Slot") & 0xFF;
            ItemStack stack = ItemStack.loadItemStackFromNBT(entry);
            if (stack == null) return false;
            if (hardware) {
                if (stack.stackSize != 1 || !Content.accepts(true, slot, stack)) return false;
            } else if (!validCargo(slot, stack)) return false;
        }
        return true;
    }

    static boolean validSlots(NBTTagList entries, int size) {
        if (entries.tagCount() > size || entries.tagCount() > 0 && entries.func_150303_d() != 10) return false;
        boolean[] seen = new boolean[size];
        for (int i = 0; i < entries.tagCount(); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            if (!entry.hasKey("Slot", 1) || !entry.hasKey("id", 2)
                || !entry.hasKey("Count", 1)
                || !entry.hasKey("Damage", 2)
                || entry.hasKey("tag") && !entry.hasKey("tag", 10)) return false;
            int slot = entry.getByte("Slot") & 0xFF;
            if (slot >= size || seen[slot] || entry.getByte("Count") <= 0) return false;
            seen[slot] = true;
        }
        return true;
    }

    static ItemStack preconfigured() {
        ItemStack item = Content.stack("robot");
        InventoryBasic devices = new InventoryBasic("oc2", false, HARDWARE_SLOTS);
        devices.setInventorySlotContents(0, Content.stack("cpu_riscv"));
        devices.setInventorySlotContents(1, Content.stack("memory_large"));
        devices.setInventorySlotContents(2, Content.stack("memory_large"));
        devices.setInventorySlotContents(
            5,
            Recipes.clientLinuxAvailable() ? Content.imaged("hard_drive_large", "hdd/sedna")
                : Content.imaged("hard_drive_small", "hdd/openos2"));
        devices.setInventorySlotContents(7, Content.imaged("flash_memory", "flash/riscv"));
        devices.setInventorySlotContents(8, Content.stack("block_operations_module"));
        NBTTagCompound tag = writable(item);
        tag.setTag(HARDWARE, serialize(devices));
        tag.setInteger(ENERGY, Config.robotEnergyStorage);
        tag.setBoolean("Preconfigured", true);
        return item;
    }

    static ItemStack[] readHardware(ItemStack item) {
        return contents(readable(item), HARDWARE, HARDWARE_SLOTS);
    }

    static ItemStack[] readCargo(ItemStack item) {
        return contents(readable(item), CARGO, CARGO_SLOTS);
    }

    static int itemEnergy(ItemStack item) {
        return Math.max(0, Math.min(Config.robotEnergyStorage, readable(item).getInteger(ENERGY)));
    }

    static int charge(ItemStack item, int amount, boolean simulate) {
        if (!Config.useEnergy || amount <= 0
            || !"robot".equals(Content.id(item))
            || item.stackSize != 1
            || !validRoot(item)) return 0;
        int stored = itemEnergy(item);
        int accepted = Math.min(amount, Math.max(0, Config.robotEnergyStorage - stored));
        if (accepted <= 0) return 0;
        ItemStack proposal = item.copy();
        writable(proposal).setInteger(ENERGY, stored + accepted);
        if (!Content.fitsPacket(proposal)) return 0;
        if (!simulate) item.setTagCompound(proposal.getTagCompound());
        return accepted;
    }

    /** OC1 transferTo permits swapping dissimilar stacks only when the entire selected stack can move. */
    static boolean transfer(IInventory cargo, int slot, int target, int count) {
        if (slot < 0 || slot >= cargo.getSizeInventory() || target < 0 || target >= cargo.getSizeInventory()) {
            throw new IllegalArgumentException("invalid inventory slot");
        }
        if (count < 0) throw new IllegalArgumentException("negative item count");
        if (slot == target || count == 0) return true;
        ItemStack from = cargo.getStackInSlot(slot);
        ItemStack to = cargo.getStackInSlot(target);
        if (from == null || from.stackSize <= 0 || !cargo.isItemValidForSlot(target, from)) return false;
        int fromLimit = Math.min(from.getMaxStackSize(), cargo.getInventoryStackLimit());
        if (to == null) {
            int amount = Math.min(count, Math.min(from.stackSize, fromLimit));
            if (amount <= 0) return false;
            cargo.setInventorySlotContents(target, cargo.decrStackSize(slot, amount));
        } else if (WorldDevices.compareStacks(from, to, true)) {
            if (!from.isStackable() || !to.isStackable() || !from.isItemEqual(to)) return false;
            int room = Math.min(to.getMaxStackSize(), cargo.getInventoryStackLimit()) - to.stackSize;
            int amount = Math.min(count, Math.min(room, from.stackSize));
            if (amount <= 0) return false;
            from.stackSize -= amount;
            to.stackSize += amount;
            if (from.stackSize == 0) cargo.setInventorySlotContents(slot, null);
            cargo.markDirty();
        } else {
            if (count < from.stackSize || from.stackSize > fromLimit
                || !cargo.isItemValidForSlot(slot, to)
                || to.stackSize <= 0
                || to.stackSize > Math.min(to.getMaxStackSize(), cargo.getInventoryStackLimit())) {
                return false;
            }
            cargo.setInventorySlotContents(slot, to);
            cargo.setInventorySlotContents(target, from);
        }
        return true;
    }

    private static boolean validRoot(ItemStack stack) {
        if (!stack.hasTagCompound()) return true;
        NBTTagCompound root = stack.getTagCompound();
        if (root.hasKey(ROBOT) && !root.hasKey(ROBOT, 10)) return false;
        NBTTagCompound tag = root.getCompoundTag(ROBOT);
        return !tag.hasKey(ENERGY) || tag.hasKey(ENERGY, 3) && tag.getInteger(ENERGY) >= 0;
    }

    private static NBTTagCompound readable(ItemStack stack) {
        return stack == null || !stack.hasTagCompound()
            || !stack.getTagCompound()
                .hasKey(ROBOT, 10) ? new NBTTagCompound()
                    : stack.getTagCompound()
                        .getCompoundTag(ROBOT);
    }

    private static NBTTagCompound writable(ItemStack stack) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        NBTTagCompound root = stack.getTagCompound();
        if (!root.hasKey(ROBOT, 10)) root.setTag(ROBOT, new NBTTagCompound());
        return root.getCompoundTag(ROBOT);
    }

    private static ItemStack[] contents(NBTTagCompound tag, String name, int size) {
        ItemStack[] items = new ItemStack[size];
        NBTTagList entries = tag.getTagList(name, 10);
        for (int i = 0; i < Math.min(size, entries.tagCount()); i++) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            int slot = entry.getByte("Slot") & 0xFF;
            if (slot >= items.length || !entry.hasKey("Slot", 1) || entry.hasKey("tag") && !entry.hasKey("tag", 10)) {
                continue;
            }
            items[slot] = ItemStack.loadItemStackFromNBT((NBTTagCompound) entry.copy());
        }
        return items;
    }

    private static NBTTagList serialize(IInventory source) {
        NBTTagList slots = new NBTTagList();
        for (int i = 0; i < source.getSizeInventory(); i++) {
            ItemStack stack = source.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0) continue;
            NBTTagCompound entry = stack.writeToNBT(new NBTTagCompound());
            entry.setByte("Slot", (byte) i);
            slots.appendTag(entry);
        }
        return slots;
    }
}
