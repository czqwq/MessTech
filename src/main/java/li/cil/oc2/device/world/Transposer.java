/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.io.IOException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTank;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.integration.oc.TransposerRate;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.rpc.RpcSide;

/** OC2 TRANSP device. OC1 physical slots are mapped separately from OC2 face-relative handler indices. */
@IODeviceDescription(name = "TRANSP")
public final class Transposer {

    private static final String PENDING = "transposerFluid";
    private static final String PENDING_ITEMS = "transposerItems";

    private final MachineHost host;
    private final DeviceTile tile;

    Transposer(MachineHost host, DeviceTile tile) {
        this.host = host;
        this.tile = tile;
    }

    private WorldAccess at(RpcSide side) {
        if (side == null) throw new IllegalArgumentException("missing side");
        World world = host.world();
        if (world == null || world.isRemote
            || tile.isInvalid()
            || tile.getWorldObj() != world
            || !world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            || world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile
            || tile.controller() != host
            || Config.ownerOnly && tile.owner() != null
                && !tile.owner()
                    .equals(host.owner())) {
            throw new IllegalStateException("device removed");
        }
        // Upstream TransposerBlock has no horizontal FACING property. Its wire indices are world directions.
        ForgeDirection direction = side.getDirection();
        return WorldAccess.neighbor(host, tile.xCoord, tile.yCoord, tile.zCoord, direction);
    }

    @RpcMethod(parameters = "side")
    public int getItemSlotCount(RpcSide side) {
        return at(side).slots();
    }

    @RpcMethod(parameters = "side")
    public int getInventorySize(RpcSide side) {
        return at(side).physicalSlots();
    }

    @RpcMethod(parameters = { "side", "slot" })
    public Map<String, Object> getStackInSlot(RpcSide side, int slot) {
        return WorldDevices.item(
            at(side).inventory()
                .physicalStack(slot));
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getInventorySlotLimit(RpcSide side, int slot) {
        return at(side).inventory()
            .physicalLimit(slot);
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getSlotStackSize(RpcSide side, int slot) {
        return at(side).inventory()
            .physicalCount(slot, false);
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getSlotMaxStackSize(RpcSide side, int slot) {
        return at(side).inventory()
            .physicalCount(slot, true);
    }

    @RpcMethod(parameters = { "side", "slot", "label" })
    public boolean setStackDisplayName(RpcSide side, int slot, String label) {
        return at(side).inventory()
            .rename(slot, label);
    }

    @RpcMethod(parameters = { "side", "slot", "dbAddress", "dbSlot" })
    public boolean store(RpcSide side, int slot, String address, int dbSlot) {
        return WorldDevices.store(
            host,
            at(side).inventory()
                .physicalStack(slot),
            address,
            dbSlot);
    }

    @RpcMethod(parameters = { "side", "slot", "dbAddress", "dbSlot", "checkNBT" })
    public boolean compareStackToDatabase(RpcSide side, int slot, String address, int dbSlot, boolean checkNBT) {
        return WorldDevices.compareStackToDatabase(
            host,
            at(side).inventory()
                .physicalStack(slot),
            address,
            dbSlot,
            checkNBT);
    }

    @RpcMethod(parameters = { "side", "firstSlot", "count" })
    public List<Map<String, Object>> getAllStacks(RpcSide side, int firstSlot, int count) {
        return WorldDevices.allStacks(at(side).inventory(), firstSlot, count);
    }

    @RpcMethod(parameters = { "side", "firstSlot", "secondSlot", "checkNBT" })
    public boolean compareInventoryStacks(RpcSide side, int firstSlot, int secondSlot, boolean checkNBT) {
        Items.Inventory inventory = at(side).inventory();
        return WorldDevices
            .compareStacks(inventory.physicalStack(firstSlot), inventory.physicalStack(secondSlot), checkNBT);
    }

    @RpcMethod(parameters = { "side", "firstSlot", "secondSlot" })
    public boolean areInventoryStacksEquivalent(RpcSide side, int firstSlot, int secondSlot) {
        Items.Inventory inventory = at(side).inventory();
        return WorldDevices
            .areStacksEquivalent(inventory.physicalStack(firstSlot), inventory.physicalStack(secondSlot));
    }

    @RpcMethod(parameters = "side")
    public String getInventoryName(RpcSide side) {
        return at(side).inventoryName();
    }

    @RpcMethod(parameters = { "side", "slot" })
    public Map<String, Object> getItemStackInSlot(RpcSide side, int slot) {
        return WorldDevices.item(
            at(side).inventory()
                .peek(slot));
    }

    @RpcMethod(parameters = { "side", "firstSlot", "count" })
    public List<Map<String, Object>> getItemStacks(RpcSide side, int firstSlot, int count) {
        return WorldDevices.itemsAt(at(side).inventory(), firstSlot, count);
    }

    @RpcMethod(parameters = { "side", "firstSlot", "secondSlot", "checkNBT" })
    public boolean compareStacks(RpcSide side, int firstSlot, int secondSlot, boolean checkNBT) {
        Items.Port inventory = at(side).inventory();
        return WorldDevices.compareStacks(inventory.peek(firstSlot), inventory.peek(secondSlot), checkNBT);
    }

    @RpcMethod(parameters = { "side", "firstSlot", "secondSlot" })
    public boolean areStacksEquivalent(RpcSide side, int firstSlot, int secondSlot) {
        Items.Port inventory = at(side).inventory();
        return WorldDevices.areStacksEquivalent(inventory.peek(firstSlot), inventory.peek(secondSlot));
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getItemSlotLimit(RpcSide side, int slot) {
        return at(side).inventory()
            .limit(slot);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "count" })
    public int moveItems(RpcSide sourceSide, RpcSide targetSide, int count) {
        return transferItems(sourceSide, Items.ANY, targetSide, Items.ANY, count, true);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "sourceSlot", "targetSide", "count" })
    public int moveItems(RpcSide sourceSide, int sourceSlot, RpcSide targetSide, int count) {
        if (sourceSlot < 0) throw new IllegalArgumentException("invalid slot");
        return transferItems(sourceSide, sourceSlot, targetSide, Items.ANY, count, false);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "sourceSlot", "targetSide", "targetSlot", "count" })
    public int moveItems(RpcSide sourceSide, int sourceSlot, RpcSide targetSide, int targetSlot, int count) {
        if (sourceSlot < 0 || targetSlot < 0) throw new IllegalArgumentException("invalid slot");
        return transferItems(sourceSide, sourceSlot, targetSide, targetSlot, count, false);
    }

    private int transferItems(RpcSide from, int sourceSlot, RpcSide to, int targetSlot, int count, boolean world) {
        WorldAccess source = at(from);
        WorldAccess target = at(to);
        if (tile.privateData()
            .hasKey(PENDING_ITEMS)) {
            return deliverItems(target.items(world), targetSlot, count);
        }
        List<Items.Port> sources = source.items(world);
        List<Items.Port> targets = source.side == target.side ? sources : target.items(world);
        return Items.transfer(sources, sourceSlot, targets, targetSlot, 0, count, this::storeItem);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "count", "sourceSlot", "targetSlot" })
    public int transferItem(RpcSide sourceSide, RpcSide targetSide, int count, int sourceSlot, int targetSlot) {
        WorldAccess source = at(sourceSide);
        WorldAccess target = at(targetSide);
        Items.Inventory sink = target.inventory();
        if (tile.privateData()
            .hasKey(PENDING_ITEMS)) {
            int slot = sink.visibleSlot(targetSlot);
            return slot == Items.HIDDEN ? 0 : deliverItems(Collections.singletonList(sink), slot, count);
        }
        Items.Inventory from = source.side == target.side ? sink : source.inventory();
        return Items.transferPhysical(from, sourceSlot, sink, targetSlot, 0, count, this::storeItem);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "sourceSlot", "targetSlot", "safe" })
    public boolean swap(RpcSide sourceSide, RpcSide targetSide, int sourceSlot, int targetSlot, boolean safe) {
        WorldAccess source = at(sourceSide);
        WorldAccess target = at(targetSide);
        if (tile.privateData()
            .hasKey(PENDING_ITEMS)) return false;
        Items.Inventory from = source.inventory();
        Items.Inventory to = source.side == target.side ? from : target.inventory();
        return Items.swap(from, sourceSlot, to, targetSlot, safe, this::storeItem);
    }

    private void storeItem(ItemStack stack) {
        NBTTagCompound data = tile.privateData();
        NBTTagList list = data.getTagList(PENDING_ITEMS, 10);
        // MC 1.7 serializes a stack count as a signed byte.
        while (stack.stackSize > 0) {
            list.appendTag(
                stack.splitStack(Math.min(64, stack.stackSize))
                    .writeToNBT(new NBTTagCompound()));
        }
        data.setTag(PENDING_ITEMS, list);
        tile.markDirty();
    }

    private int deliverItems(List<Items.Port> targets, int targetSlot, int count) {
        NBTTagCompound data = tile.privateData();
        NBTTagList list = data.getTagList(PENDING_ITEMS, 10);
        ItemStack pending = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(0));
        if (Items.empty(pending)) throw new IllegalStateException("invalid item remainder");
        InventoryBasic buffer = new InventoryBasic("transposer", false, 1);
        buffer.setInventorySlotContents(0, pending);
        int delivered = Items.transfer(
            Collections.singletonList(Items.internal(buffer)),
            0,
            targets,
            targetSlot,
            0,
            count,
            this::storeItem);
        if (delivered > 0) {
            ItemStack remaining = buffer.getStackInSlot(0);
            if (Items.empty(remaining)) list.removeTag(0);
            else list.func_150304_a(0, remaining.writeToNBT(new NBTTagCompound()));
            if (list.tagCount() == 0) data.removeTag(PENDING_ITEMS);
            tile.markDirty();
        }
        return delivered;
    }

    @RpcMethod(parameters = "side")
    public int getFluidTankCount(RpcSide side) {
        return at(side).tanks();
    }

    @RpcMethod(parameters = { "side", "tank" })
    public Map<String, Object> getFluidInTank(RpcSide side, int tank) {
        return WorldDevices.fluid(
            at(side).tank()
                .info(tank).fluid);
    }

    @RpcMethod(parameters = { "side", "tank" })
    public int getFluidTankCapacity(RpcSide side, int tank) {
        return Math.max(
            0,
            at(side).tank()
                .info(tank).capacity);
    }

    private FluidItems container(RpcSide side, int slot) {
        return FluidItems.inspect(
            at(side).inventory()
                .physicalStack(slot));
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getContainerCapacityInSlot(RpcSide side, int slot) {
        FluidItems item = container(side, slot);
        return item == null ? -1 : item.capacity();
    }

    @RpcMethod(parameters = { "side", "slot" })
    public int getContainerLevelInSlot(RpcSide side, int slot) {
        FluidItems item = container(side, slot);
        if (item == null) return -1;
        FluidStack fluid = item.contents();
        return fluid == null ? 0 : fluid.amount;
    }

    @RpcMethod(parameters = { "side", "slot" })
    public Map<String, Object> getFluidInContainerInSlot(RpcSide side, int slot) {
        FluidItems item = container(side, slot);
        return item == null ? null : WorldDevices.fluid(item.contents());
    }

    /** Resolve each face once, including the two halves of a chest and any inventory-bearing entity. */
    private final class Inventories {

        private final Map<ForgeDirection, Items.Inventory> sides = new EnumMap<>(ForgeDirection.class);

        private Items.Inventory inventory(RpcSide side) {
            WorldAccess location = at(side);
            return sides.computeIfAbsent(location.side, ignored -> location.inventory());
        }

        ContainerTransfers.Container exchange(RpcSide side, int slot, RpcSide output, int outputSlot) {
            return new ContainerTransfers.Container(inventory(side), slot, inventory(output), outputSlot);
        }
    }

    private ContainerTransfers exchanges() {
        NBTTagCompound data = tile.privateData();
        if (data.hasKey(PENDING_ITEMS) || data.hasKey(PENDING)) {
            throw new IllegalStateException("deliver pending items or fluid before exchanging containers");
        }
        return new ContainerTransfers(this::storeItem, this::storeRemainder);
    }

    @RpcMethod(
        energy = 1,
        parameters = { "tankSide", "inventorySide", "inventorySlot", "count", "sourceTank", "outputSide",
            "outputSlot" })
    public int transferFluidFromTankToContainer(RpcSide tankSide, RpcSide inventorySide, int slot, int count,
        int sourceTank, RpcSide outputSide, int outputSlot) {
        Fluids.Port tank = at(tankSide).tank();
        return exchanges()
            .fromTank(tank, sourceTank, new Inventories().exchange(inventorySide, slot, outputSide, outputSlot), count);
    }

    @RpcMethod(
        energy = 1,
        parameters = { "inventorySide", "inventorySlot", "tankSide", "count", "outputSide", "outputSlot" })
    public int transferFluidFromContainerToTank(RpcSide inventorySide, int slot, RpcSide tankSide, int count,
        RpcSide outputSide, int outputSlot) {
        Fluids.Port tank = at(tankSide).tank();
        return exchanges().toTank(new Inventories().exchange(inventorySide, slot, outputSide, outputSlot), tank, count);
    }

    @RpcMethod(
        energy = 1,
        parameters = { "sourceSide", "sourceSlot", "sinkSide", "sinkSlot", "count", "sourceOutputSide",
            "sinkOutputSide", "sourceOutputSlot", "sinkOutputSlot" })
    public int transferFluidBetweenContainers(RpcSide sourceSide, int sourceSlot, RpcSide sinkSide, int sinkSlot,
        int count, RpcSide sourceOutputSide, RpcSide sinkOutputSide, int sourceOutputSlot, int sinkOutputSlot) {
        Inventories inventories = new Inventories();
        return exchanges().between(
            inventories.exchange(sourceSide, sourceSlot, sourceOutputSide, sourceOutputSlot),
            inventories.exchange(sinkSide, sinkSlot, sinkOutputSide, sinkOutputSlot),
            count);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "amount" })
    public int moveFluid(RpcSide sourceSide, RpcSide targetSide, int amount) {
        return transferFluid(sourceSide, targetSide, amount, -1, true);
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "amount", "sourceTank" })
    public int moveFluid(RpcSide sourceSide, RpcSide targetSide, int amount, int sourceTank) {
        if (sourceTank < 0) throw new IllegalArgumentException("invalid tank");
        return transferFluid(sourceSide, targetSide, amount, sourceTank, false);
    }

    @RpcMethod
    public int getFluidTransferRate() {
        return TransposerRate.get(tile.privateData());
    }

    @RpcMethod(energy = 1, parameters = { "sourceSide", "targetSide", "amount", "sourceTank" })
    public int transferFluid(RpcSide sourceSide, RpcSide targetSide, int amount, int sourceTank) {
        if (sourceTank < -1) throw new IllegalArgumentException("invalid tank");
        if (getFluidTransferRate() == 0) return 0;
        return transferFluid(sourceSide, targetSide, amount, sourceTank, true);
    }

    private int transferFluid(RpcSide from, RpcSide to, int amount, int sourceTank, boolean world) {
        WorldAccess source = at(from);
        WorldAccess target = at(to);
        if (source.side == target.side || amount <= 0) return 0;
        List<Fluids.Port> targets = target.fluids(world);
        NBTTagCompound data = tile.privateData();
        if (data.hasKey(PENDING)) {
            // A third-party handler may accept less than simulated and its source may be output-only.
            // Drain the single outstanding remainder before taking anything else from the world.
            FluidStack pending = FluidStack.loadFluidStackFromNBT(data.getCompoundTag(PENDING));
            if (Fluids.empty(pending)) throw new IllegalStateException("invalid fluid remainder");
            FluidTank buffer = new FluidTank(pending, pending.amount);
            int delivered = Fluids.transfer(Collections.singletonList(new Fluids.Tank(buffer)), targets, amount, -1);
            if (delivered > 0) storeRemainder(buffer.getFluid());
            return delivered;
        }
        return Fluids.transfer(source.fluids(world), targets, amount, sourceTank, this::storeRemainder);
    }

    private void storeRemainder(FluidStack fluid) {
        if (Fluids.empty(fluid)) tile.privateData()
            .removeTag(PENDING);
        else tile.privateData()
            .setTag(PENDING, fluid.writeToNBT(new NBTTagCompound()));
        tile.markDirty();
    }

    private static RpcSide side(IOInputStream args) throws IOException {
        return RpcSide.byIndex(args.readU8());
    }

    @IOCallback(1)
    public void getItemSlotCount(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getItemSlotCount(side(args))));
    }

    @IOCallback(2)
    public void getItemSlots(IOInputStream args, IOOutputStream out) throws IOException {
        WorldDevices.writeSlots(at(side(args)).inventory(), args, out);
    }

    @IOCallback(3)
    public void getItemSlotLimit(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getItemSlotLimit(side(args), args.readU8())));
    }

    @IOCallback(value = 4, energy = 1)
    public void moveItems(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(moveItems(side(args), args.readU8(), side(args), args.readU8(), args.readU8()));
    }

    @IOCallback(value = 5, energy = 1)
    public void moveItemsAny(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(moveItems(side(args), side(args), args.readU8()));
    }

    @IOCallback(6)
    public void getFluidTankCount(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(Math.min(255, getFluidTankCount(side(args))));
    }

    @IOCallback(7)
    public void getFluidTanks(IOInputStream args, IOOutputStream out) throws IOException {
        WorldDevices.writeTanks(at(side(args)).tank(), args, out);
    }

    @IOCallback(8)
    public void getFluidTankCapacity(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(getFluidTankCapacity(side(args), args.readU8()));
    }

    @IOCallback(value = 9, energy = 1)
    public void moveFluid(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU32(moveFluid(side(args), side(args), (int) Math.min(Integer.MAX_VALUE, args.readU32())));
    }
}
