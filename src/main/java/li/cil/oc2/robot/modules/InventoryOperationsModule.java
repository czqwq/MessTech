/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.Loader;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "INVOPS")
public final class InventoryOperationsModule extends RobotModule {

    InventoryOperationsModule(RobotEntity robot, int slot) {
        super(robot, slot);
    }

    @RpcMethod
    public int getItemSlotCount() {
        return getItemSlotCount(null);
    }

    @RpcMethod(parameters = "side")
    public int getItemSlotCount(String side) {
        return WorldDevices.itemSlots(robot, direction(side));
    }

    @RpcMethod
    public String getInventoryName() {
        return getInventoryName(null);
    }

    @RpcMethod(parameters = "side")
    public String getInventoryName(String side) {
        return WorldDevices.inventoryName(robot, direction(side));
    }

    @RpcMethod(parameters = "slot")
    public Map<String, Object> getItemStackInSlot(int slot) {
        return getItemStackInSlot(slot, null);
    }

    @RpcMethod(parameters = { "slot", "side" })
    public Map<String, Object> getItemStackInSlot(int slot, String side) {
        return WorldDevices.item(WorldDevices.itemAt(robot, direction(side), slot));
    }

    @RpcMethod(parameters = { "firstSlot", "count" })
    public List<Map<String, Object>> getItemStacks(int firstSlot, int count) {
        return getItemStacks(firstSlot, count, null);
    }

    @RpcMethod(parameters = { "firstSlot", "count", "side" })
    public List<Map<String, Object>> getItemStacks(int firstSlot, int count, String side) {
        return WorldDevices.itemsAt(robot, direction(side), firstSlot, count);
    }

    @RpcMethod(parameters = { "firstSlot", "secondSlot", "checkNBT", "side" })
    public boolean compareStacks(int firstSlot, int secondSlot, boolean checkNBT, String side) {
        ForgeDirection dir = direction(side);
        return WorldDevices.compareStacks(
            WorldDevices.itemAt(robot, dir, firstSlot),
            WorldDevices.itemAt(robot, dir, secondSlot),
            checkNBT);
    }

    @RpcMethod(parameters = { "firstSlot", "secondSlot", "side" })
    public boolean areStacksEquivalent(int firstSlot, int secondSlot, String side) {
        ForgeDirection dir = direction(side);
        return WorldDevices.areStacksEquivalent(
            WorldDevices.itemAt(robot, dir, firstSlot),
            WorldDevices.itemAt(robot, dir, secondSlot));
    }

    @RpcMethod(parameters = "slot")
    public int getItemSlotLimit(int slot) {
        return getItemSlotLimit(slot, null);
    }

    @RpcMethod(parameters = { "slot", "side" })
    public int getItemSlotLimit(int slot, String side) {
        return WorldDevices.slotLimit(robot, direction(side), slot);
    }

    // OC1 addresses physical slots, while native OC2 enumerates accessible slots of a sided inventory.
    @RpcMethod(parameters = "side")
    public int getInventorySize(String side) {
        return WorldDevices.inventorySize(robot, direction(side));
    }

    @RpcMethod(parameters = { "slot", "side" })
    public int getInventorySlotLimit(int slot, String side) {
        return WorldDevices.inventorySlotLimit(robot, direction(side), slot);
    }

    @RpcMethod(parameters = { "slot", "side" })
    public Map<String, Object> getStackInSlot(int slot, String side) {
        return WorldDevices.item(WorldDevices.stackInSlot(robot, direction(side), slot));
    }

    @RpcMethod(parameters = { "firstSlot", "count", "side" })
    public List<Map<String, Object>> getAllStacks(int firstSlot, int count, String side) {
        return WorldDevices.allStacks(robot, direction(side), firstSlot, count);
    }

    @RpcMethod(parameters = { "firstSlot", "secondSlot", "checkNBT", "side" })
    public boolean compareInventoryStacks(int firstSlot, int secondSlot, boolean checkNBT, String side) {
        ForgeDirection dir = direction(side);
        return WorldDevices.compareStacks(
            WorldDevices.stackInSlot(robot, dir, firstSlot),
            WorldDevices.stackInSlot(robot, dir, secondSlot),
            checkNBT);
    }

    @RpcMethod(parameters = { "firstSlot", "secondSlot", "side" })
    public boolean areInventoryStacksEquivalent(int firstSlot, int secondSlot, String side) {
        ForgeDirection dir = direction(side);
        return WorldDevices.areStacksEquivalent(
            WorldDevices.stackInSlot(robot, dir, firstSlot),
            WorldDevices.stackInSlot(robot, dir, secondSlot));
    }

    @RpcMethod(energy = 1, parameters = { "fromSlot", "count", "side" })
    public int suckFromSlot(int fromSlot, int count, String side) {
        if (fromSlot < 0) throw new IllegalArgumentException("slot out of range");
        return count <= 0 ? 0
            : WorldDevices.takeFromSlot(robot, direction(side), fromSlot, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = { "intoSlot", "count", "side" })
    public int dropIntoSlot(int intoSlot, int count, String side) {
        if (intoSlot < 0) throw new IllegalArgumentException("slot out of range");
        return count <= 0 ? 0
            : WorldDevices.dropIntoSlot(robot, direction(side), intoSlot, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = { "fromSlot", "intoSlot", "count" })
    public int move(int fromSlot, int intoSlot, int count) {
        IInventory inventory = cargo();
        checkSlot(fromSlot, inventory.getSizeInventory());
        checkSlot(intoSlot, inventory.getSizeInventory());
        if (fromSlot == intoSlot || count <= 0) return 0;
        return WorldDevices.move(robot, inventory, fromSlot, inventory, intoSlot, count);
    }

    @RpcMethod(energy = 1, parameters = "count")
    public int drop(int count) {
        return drop(count, null);
    }

    @RpcMethod(energy = 1, parameters = { "count", "side" })
    public int drop(int count, String side) {
        return count <= 0 ? 0 : WorldDevices.drop(robot, direction(side), -1, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = { "intoSlot", "count" })
    public int dropInto(int intoSlot, int count) {
        return dropInto(intoSlot, count, null);
    }

    @RpcMethod(energy = 1, parameters = { "intoSlot", "count", "side" })
    public int dropInto(int intoSlot, int count, String side) {
        // A sentinel is internal to the world adapter. A guest cannot opt into a world drop via dropInto.
        if (intoSlot < 0) throw new IllegalArgumentException("slot out of range");
        return count <= 0 ? 0 : WorldDevices.drop(robot, direction(side), intoSlot, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = "count")
    public int take(int count) {
        return take(count, null);
    }

    @RpcMethod(energy = 1, parameters = { "count", "side" })
    public int take(int count, String side) {
        return count <= 0 ? 0 : WorldDevices.take(robot, direction(side), -1, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = { "fromSlot", "count" })
    public int takeFrom(int fromSlot, int count) {
        return takeFrom(fromSlot, count, null);
    }

    @RpcMethod(energy = 1, parameters = { "fromSlot", "count", "side" })
    public int takeFrom(int fromSlot, int count, String side) {
        if (fromSlot < 0) throw new IllegalArgumentException("slot out of range");
        return count <= 0 ? 0 : WorldDevices.take(robot, direction(side), fromSlot, robot.selectedSlot(), count);
    }

    @RpcMethod(energy = 1, parameters = { "fromSlot", "count" })
    public int moveInto(int fromSlot, int count) {
        return transferContainer(fromSlot, count, true);
    }

    @RpcMethod(energy = 1, parameters = { "intoSlot", "count" })
    public int moveFrom(int intoSlot, int count) {
        return transferContainer(intoSlot, count, false);
    }

    private int transferContainer(int index, int count, boolean into) {
        IInventory cargo = cargo();
        checkSlot(index, cargo.getSizeInventory());
        if (index == robot.selectedSlot() || count <= 0) return 0;
        ItemStack stack = cargo.getStackInSlot(robot.selectedSlot());
        if (stack == null || stack.stackSize != 1) throw new IllegalArgumentException("select one container");
        RobotPlayer player = Loader.isModLoaded("OpenComputers") ? actor() : null;
        try {
            return transferContainer(cargo, stack, player, index, count, into);
        } finally {
            if (player != null) player.returnItems(robot, robot.selectedSlot());
        }
    }

    private int transferContainer(IInventory cargo, ItemStack stack, RobotPlayer player, int index, int count,
        boolean into) {
        IInventory container = player == null ? null : OpenComputersInventory.open(stack, player);
        if (container == null && Loader.isModLoaded("gregtech")) container = ToolboxInventory.open(stack);
        // OC database upgrades expose a zero-limit inventory of ghost stacks.
        if (container == null || container == cargo || container.getInventoryStackLimit() <= 0) {
            throw new IllegalArgumentException("no physical item inventory");
        }
        int moved = into ? WorldDevices.move(robot, cargo, index, container, -1, count)
            : WorldDevices.move(robot, container, -1, cargo, index, count);
        if (moved > 0) {
            container.markDirty();
            cargo.markDirty();
        }
        return moved;
    }

    private static final class OpenComputersInventory {

        static IInventory open(ItemStack stack, RobotPlayer player) {
            return li.cil.oc.api.Driver.inventoryFor(stack, player);
        }
    }

    private static final class ToolboxInventory {

        static IInventory open(ItemStack stack) {
            if (stack.getItem() instanceof gregtech.common.items.ItemGTToolbox) {
                return new gregtech.common.items.toolbox.ToolboxDelegateInventory(stack);
            }
            return null;
        }
    }

    @IOCallback(value = 1, energy = 1)
    public void move(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(move(args.readU8(), args.readU8(), args.readU8()));
    }

    @IOCallback(value = 2, energy = 1)
    public void drop(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(drop(args.readU8(), side(args.readU8())));
    }

    @IOCallback(value = 3, energy = 1)
    public void dropInto(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(dropInto(args.readU8(), args.readU8(), side(args.readU8())));
    }

    @IOCallback(value = 4, energy = 1)
    public void take(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(take(args.readU8(), side(args.readU8())));
    }

    @IOCallback(value = 5, energy = 1)
    public void takeFrom(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(takeFrom(args.readU8(), args.readU8(), side(args.readU8())));
    }

    @IOCallback(value = 6, energy = 1)
    public void moveInto(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(moveInto(args.readU8(), args.readU8()));
    }

    @IOCallback(value = 7, energy = 1)
    public void moveFrom(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(moveFrom(args.readU8(), args.readU8()));
    }

    @IOCallback(8)
    public void getItemSlotCount(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getItemSlotCount(side(args.readU8()))));
    }

    @IOCallback(9)
    public void getItemSlots(IOInputStream args, IOOutputStream out) throws IOException {
        WorldDevices.writeSlots(robot, direction(side(args.readU8())), args, out);
    }

    @IOCallback(10)
    public void getItemSlotLimit(IOInputStream args, IOOutputStream out) throws IOException {
        String side = side(args.readU8());
        out.writeU8(Math.min(255, getItemSlotLimit(args.readU8(), side)));
    }
}
