/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;
import net.minecraftforge.fluids.IFluidContainerItem;

import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "TNKOPS")
public final class TankOperationsModule extends RobotModule {

    TankOperationsModule(RobotEntity robot, int slot) {
        super(robot, slot);
    }

    @RpcMethod
    public int getFluidTankCount() {
        return getFluidTankCount(null);
    }

    @RpcMethod(parameters = "side")
    public int getFluidTankCount(String side) {
        return WorldDevices.tanks(robot, direction(side));
    }

    @RpcMethod(parameters = "tank")
    public Map<String, Object> getFluidInTank(int tank) {
        return getFluidInTank(tank, null);
    }

    @RpcMethod(parameters = { "tank", "side" })
    public Map<String, Object> getFluidInTank(int tank, String side) {
        ForgeDirection dir = direction(side);
        FluidStack fluid = WorldDevices.fluidAt(robot, dir, tank);
        return describe(fluid, WorldDevices.tankCapacity(robot, dir, tank));
    }

    @RpcMethod(parameters = "tank")
    public int getFluidTankCapacity(int tank) {
        return getFluidTankCapacity(tank, null);
    }

    @RpcMethod(parameters = { "tank", "side" })
    public int getFluidTankCapacity(int tank, String side) {
        return WorldDevices.tankCapacity(robot, direction(side), tank);
    }

    @RpcMethod(energy = 1, parameters = "amount")
    public int fill(int amount) {
        return fill(amount, null);
    }

    @RpcMethod(energy = 1, parameters = { "amount", "side" })
    public int fill(int amount, String side) {
        if (amount <= 0) return 0;
        int moved = WorldDevices.fill(robot, direction(side), robot.tank(), amount);
        if (moved > 0) robot.changed();
        return moved;
    }

    @RpcMethod(energy = 1, parameters = "amount")
    public int drain(int amount) {
        return drain(amount, null);
    }

    @RpcMethod(energy = 1, parameters = { "amount", "side" })
    public int drain(int amount, String side) {
        if (amount <= 0) return 0;
        int moved = WorldDevices.drain(robot, direction(side), robot.tank(), amount);
        if (moved > 0) robot.changed();
        return moved;
    }

    @RpcMethod(energy = 1, parameters = "amount")
    public int moveInto(int amount) {
        return transferContainer(amount, true);
    }

    @RpcMethod(energy = 1, parameters = "amount")
    public int moveFrom(int amount) {
        return transferContainer(amount, false);
    }

    @RpcMethod
    public int getTankLevelInSlot() {
        return getTankLevelInSlot(robot.selectedSlot());
    }

    @RpcMethod(parameters = "slot")
    public int getTankLevelInSlot(int slot) {
        FluidStack fluid = contents(one(slot));
        return fluid == null ? 0 : fluid.amount;
    }

    @RpcMethod
    public int getTankCapacityInSlot() {
        return getTankCapacityInSlot(robot.selectedSlot());
    }

    @RpcMethod(parameters = "slot")
    public int getTankCapacityInSlot(int slot) {
        ItemStack item = one(slot);
        if (item.getItem() instanceof IFluidContainerItem dynamic) return dynamic.getCapacity(item);
        int capacity = FluidContainerRegistry.getContainerCapacity(
            robot.tank()
                .getFluid(),
            item);
        if (capacity <= 0) {
            capacity = FluidContainerRegistry.getContainerCapacity(new FluidStack(FluidRegistry.WATER, 1000), item);
        }
        return capacity;
    }

    @RpcMethod
    public Map<String, Object> getFluidInTankInSlot() {
        return getFluidInTankInSlot(robot.selectedSlot());
    }

    @RpcMethod(parameters = "slot")
    public Map<String, Object> getFluidInTankInSlot(int slot) {
        return describe(contents(one(slot)), getTankCapacityInSlot(slot));
    }

    private static Map<String, Object> describe(FluidStack fluid, int capacity) {
        Map<String, Object> described = WorldDevices.fluid(fluid);
        if (described == null) return null;
        Map<String, Object> result = new LinkedHashMap<>(described);
        result.put("capacity", capacity);
        return result;
    }

    private ItemStack one(int slot) {
        IInventory cargo = cargo();
        ItemStack item = copy(cargo.getStackInSlot(checkSlot(slot, cargo.getSizeInventory())));
        if (item == null) throw new IllegalArgumentException("empty slot");
        item.stackSize = 1;
        return item;
    }

    private static FluidStack contents(ItemStack item) {
        if (item.getItem() instanceof IFluidContainerItem dynamic) {
            FluidStack fluid = dynamic.getFluid(item);
            return fluid == null ? null : fluid.copy();
        }
        return FluidContainerRegistry.getFluidForFilledItem(item);
    }

    /** Stage the exchange using a single copied container. A full cargo bay must never lose a bucket. */
    private int transferContainer(int amount, boolean into) {
        if (amount <= 0) return 0;
        int slot = robot.selectedSlot();
        Cargo plan = new Cargo(cargo());
        ItemStack item = one(slot);
        FluidTank tank = robot.tank();
        FluidStack original = tank.getFluid() == null ? null
            : tank.getFluid()
                .copy();
        FluidTank staged = new FluidTank(original == null ? null : original.copy(), tank.getCapacity());
        if (into) {
            FluidStack available = staged.drain(amount, false);
            if (available == null || available.amount <= 0) return 0;
            if (item.getItem() instanceof IFluidContainerItem dynamic) {
                FluidStack before = contents(item);
                if (before != null && (before.amount < 0 || !before.isFluidEqual(available))) return 0;
                int filled = dynamic.fill(item, available.copy(), true);
                if (item.getItem() != dynamic || item.stackSize != 1 || filled <= 0 || filled > available.amount)
                    return 0;
                FluidStack after = contents(item);
                if (after == null || !after.isFluidEqual(available)
                    || after.amount > dynamic.getCapacity(item)
                    || after.amount - (before == null ? 0 : before.amount) != filled) return 0;
                staged.drain(filled, true);
            } else {
                ItemStack empty = item;
                item = FluidContainerRegistry.fillFluidContainer(available, empty);
                if (item == null
                    || !ItemStack.areItemStacksEqual(empty, FluidContainerRegistry.drainFluidContainer(item))) {
                    return 0;
                }
                FluidStack filled = FluidContainerRegistry.getFluidForFilledItem(item);
                if (filled == null || !filled.isFluidEqual(available)
                    || filled.amount <= 0
                    || filled.amount > available.amount) {
                    return 0;
                }
                staged.drain(filled.amount, true);
            }
        } else {
            FluidStack fluid = contents(item);
            if (fluid == null || fluid.amount <= 0) return 0;
            int limit = Math.min(amount, staged.fill(fluid, false));
            if (limit <= 0) return 0;
            if (item.getItem() instanceof IFluidContainerItem dynamic) {
                FluidStack drained = dynamic.drain(item, limit, true);
                if (item.getItem() != dynamic || item.stackSize != 1
                    || drained == null
                    || drained.amount <= 0
                    || drained.amount > limit
                    || !fluid.isFluidEqual(drained)) {
                    return 0;
                }
                FluidStack after = contents(item);
                if (after != null && (!after.isFluidEqual(fluid) || after.amount < 0)
                    || (after == null ? 0 : after.amount) != fluid.amount - drained.amount) return 0;
                staged.fill(drained, true);
            } else {
                if (fluid.amount > limit) return 0;
                ItemStack empty = FluidContainerRegistry.drainFluidContainer(item);
                // Forge 1.7 represents a missing empty container with a dummy vanilla bucket.
                // Only return a real reversible pair, never let one-way registrations mint buckets.
                ItemStack refilled = FluidContainerRegistry.fillFluidContainer(fluid, empty);
                if (!ItemStack.areItemStacksEqual(refilled, item)) return 0;
                staged.fill(fluid, true);
                item = empty;
            }
        }
        int moved = Math.abs((original == null ? 0 : original.amount) - staged.getFluidAmount());
        if (moved <= 0 || !plan.replaceOne(slot, item)) return 0;
        if (original == null ? tank.getFluid() != null : !original.isFluidStackIdentical(tank.getFluid())) return 0;
        if (!plan.commit()) return 0;
        tank.setFluid(staged.getFluid());
        robot.changed();
        return moved;
    }

    private static int amount(IOInputStream args) throws IOException {
        return (int) Math.min(Integer.MAX_VALUE, args.readU32());
    }

    @IOCallback(value = 1, energy = 1)
    public void fill(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(fill(amount(args), side(args.readU8())));
    }

    @IOCallback(value = 2, energy = 1)
    public void drain(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(drain(amount(args), side(args.readU8())));
    }

    @IOCallback(value = 3, energy = 1)
    public void moveInto(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(moveInto(amount(args)));
    }

    @IOCallback(value = 4, energy = 1)
    public void moveFrom(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(moveFrom(amount(args)));
    }

    @IOCallback(5)
    public void getFluidTankCount(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getFluidTankCount(side(args.readU8()))));
    }

    @IOCallback(6)
    public void getFluidTanks(IOInputStream args, IOOutputStream out) throws IOException {
        WorldDevices.writeTanks(robot, direction(side(args.readU8())), args, out);
    }

    @IOCallback(7)
    public void getFluidTankCapacity(IOInputStream args, IOOutputStream out) throws IOException {
        String side = side(args.readU8());
        out.writeU32(getFluidTankCapacity(args.readU8(), side));
    }
}
