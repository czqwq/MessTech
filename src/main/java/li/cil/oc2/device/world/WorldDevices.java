/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntFunction;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.oredict.OreDictionary;

import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.SystemDevice;

/** Common world I/O for the device bus, transposer, and robot modules. All calls are on the server thread. */
public final class WorldDevices {

    private WorldDevices() {}

    public static void addDevices(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        if ("transposer".equals(tile.kind())) {
            out.add(new RpcDevice(tile.deviceId(), "transposer", new Transposer(host, tile)));
        }
    }

    /** The energy module calls this for OC2's own power buffers, including those without an external RF port. */
    public static void addEnergy(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        out.add(new RpcDevice(tile.deviceId(), "energy_storage", new BusDevices.Power(host, tile)));
    }

    /** The side is the face of the target touching the interface, not the cable's outward direction. */
    public static void addDevices(MachineHost host, int x, int y, int z, ForgeDirection side, UUID id, String[] aliases,
        List<RpcDevice> out) {
        BusDevices.attach(new WorldAccess(host, x, y, z, side), id, aliases, out);
    }

    public static boolean canAccess(MachineHost host, int x, int y, int z, ForgeDirection side) {
        return new WorldAccess(host, x, y, z, side).allowed();
    }

    /** Do not serialize arbitrary item NBT. In particular this must not reveal other devices' storage identifiers. */
    public static Map<String, Object> item(ItemStack stack) {
        if (Items.empty(stack)) return null;
        Map<String, Object> result = new LinkedHashMap<>();
        String id = Item.itemRegistry.getNameForObject(stack.getItem());
        result.put("id", id);
        result.put("name", id);
        result.put("count", stack.stackSize);
        result.put("size", stack.stackSize);
        result.put("maxStackSize", stack.getMaxStackSize());
        result.put("maxSize", stack.getMaxStackSize());
        result.put("damage", stack.getItemDamage());
        result.put("maxDamage", stack.getMaxDamage());
        String label = bounded(stack.getDisplayName());
        result.put("label", label);
        result.put("displayName", label);
        result.put("hasTag", stack.hasTagCompound());
        Map<String, Object> components = new LinkedHashMap<>();
        if (stack.isItemStackDamageable() && stack.getItemDamage() > 0) {
            components.put("minecraft:damage", stack.getItemDamage());
        }
        if (stack.hasTagCompound()) {
            NBTTagCompound tag = stack.getTagCompound();
            NBTTagCompound display = tag.getCompoundTag("display");
            if (stack.hasDisplayName()) components.put("minecraft:custom_name", label);
            if (display.hasKey("color", 99)) components.put("minecraft:dyed_color", display.getInteger("color"));
            if (tag.hasKey("RepairCost", 99)) components.put("minecraft:repair_cost", stack.getRepairCost());
            if (tag.hasKey("oc2Capacity", 3)) {
                components.put(
                    "minecraft:custom_data",
                    Collections
                        .singletonMap("oc2", Collections.singletonMap("capacity", tag.getInteger("oc2Capacity"))));
            }
            NBTTagList lore = display.getTagList("Lore", 8);
            if (lore.tagCount() > 0) {
                List<String> lines = new ArrayList<>();
                for (int i = 0; i < Math.min(8, lore.tagCount()); i++) lines.add(bounded(lore.getStringTagAt(i)));
                result.put("lore", String.join("\n", lines));
                components.put("minecraft:lore", lines);
            }
        }
        if (!components.isEmpty()) result.put("components", components);
        return result;
    }

    private static String bounded(String text) {
        return text != null && text.length() > 256 ? text.substring(0, 256) : text;
    }

    /** OC1 compares item variants but ignores durability. Actual transfer uses strict stackability instead. */
    public static boolean compareStacks(ItemStack first, ItemStack second, boolean checkNbt) {
        return first == second || first != null && second != null
            && first.getItem() == second.getItem()
            && (!first.getHasSubtypes() || first.getItemDamage() == second.getItemDamage())
            && (!checkNbt || ItemStack.areItemStackTagsEqual(first, second));
    }

    public static boolean areStacksEquivalent(ItemStack first, ItemStack second) {
        if (first == second) return true;
        if (first == null || second == null) return false;
        int[] secondIds = OreDictionary.getOreIDs(second);
        for (int id : OreDictionary.getOreIDs(first)) {
            for (int other : secondIds) {
                if (id == other) return true;
            }
        }
        return false;
    }

    public static Map<String, Object> fluid(FluidStack stack) {
        if (Fluids.empty(stack)) return null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", SystemDevice.fluidName(stack.getFluid()));
        result.put(
            "name",
            stack.getFluid()
                .getName());
        result.put("hasTag", stack.tag != null);
        result.put("amount", stack.amount);
        result.put("label", bounded(stack.getLocalizedName()));
        return result;
    }

    public static void writeItem(ItemStack stack, IOOutputStream out) throws IOException {
        if (Items.empty(stack)) {
            out.writeU32(0);
            return;
        }
        out.writeU16(protocolId(Item.getIdFromItem(stack.getItem())));
        out.writeU8(Math.min(255, stack.stackSize));
        int max = stack.isItemStackDamageable() ? stack.getMaxDamage() : 0;
        int damage = max <= 0 ? 0 : (int) Math.ceil(stack.getItemDamage() * 255.0 / max);
        out.writeU8(Math.max(0, Math.min(255, damage)));
    }

    public static void writeFluid(FluidStack stack, IOOutputStream out) throws IOException {
        if (Fluids.empty(stack)) {
            out.writeU16(0);
            out.writeU32(0);
            return;
        }
        out.writeU16(protocolId(FluidRegistry.getFluidID(stack.getFluid())));
        out.writeU32(stack.amount);
    }

    private static int protocolId(int id) throws IOException {
        if (id < 0 || id > 0xFFFF) throw new IOException("registry id exceeds 16 bits");
        return id;
    }

    static int check(int index, int size) {
        if (index < 0 || index >= size) throw new IllegalArgumentException("index out of range: " + index);
        return index;
    }

    static int batchSize(int first, int count, int size, int max) {
        check(first, size);
        if (count < 1 || count > max) throw new IllegalArgumentException("invalid batch size: " + count);
        return Math.min(size - first, count);
    }

    static void writeSlots(Items.Port items, IOInputStream args, IOOutputStream out) throws IOException {
        int first = args.readU8();
        int count = batchSize(first, args.readU8(), items.size(), 64);
        for (int i = first; i < first + count; i++) writeItem(items.peek(i), out);
    }

    static void writeTanks(Fluids.Port fluids, IOInputStream args, IOOutputStream out) throws IOException {
        int first = args.readU8();
        int count = batchSize(first, args.readU8(), fluids.size(), 42);
        for (int i = first; i < first + count; i++) writeFluid(fluids.info(i).fluid, out);
    }

    private static WorldAccess adjacent(MachineHost host, ForgeDirection direction) {
        return WorldAccess.neighbor(host, host.x(), host.y(), host.z(), direction);
    }

    public static int itemSlots(MachineHost host, ForgeDirection dir) {
        return adjacent(host, dir).slots();
    }

    public static int inventorySize(MachineHost host, ForgeDirection dir) {
        return adjacent(host, dir).physicalSlots();
    }

    public static int inventorySlotLimit(MachineHost host, ForgeDirection dir, int slot) {
        return adjacent(host, dir).inventory()
            .physicalLimit(slot);
    }

    public static String inventoryName(MachineHost host, ForgeDirection dir) {
        return adjacent(host, dir).inventoryName();
    }

    public static ItemStack itemAt(MachineHost host, ForgeDirection dir, int slot) {
        return ItemStack.copyItemStack(
            adjacent(host, dir).inventory()
                .peek(slot));
    }

    public static ItemStack stackInSlot(MachineHost host, ForgeDirection dir, int slot) {
        return ItemStack.copyItemStack(
            adjacent(host, dir).inventory()
                .physicalStack(slot));
    }

    public static List<Map<String, Object>> allStacks(MachineHost host, ForgeDirection dir, int firstSlot, int count) {
        return allStacks(adjacent(host, dir).inventory(), firstSlot, count);
    }

    static List<Map<String, Object>> allStacks(Items.Inventory inventory, int first, int requested) {
        return stacks(inventory::physicalStack, first, batchSize(first, requested, inventory.physicalSize(), 64));
    }

    public static List<Map<String, Object>> itemsAt(MachineHost host, ForgeDirection dir, int firstSlot, int count) {
        return itemsAt(adjacent(host, dir).inventory(), firstSlot, count);
    }

    static List<Map<String, Object>> itemsAt(Items.Port inventory, int first, int requested) {
        return stacks(inventory::peek, first, batchSize(first, requested, inventory.size(), 64));
    }

    private static List<Map<String, Object>> stacks(IntFunction<ItemStack> lookup, int first, int count) {
        List<Map<String, Object>> result = new ArrayList<>(count);
        for (int i = first; i < first + count; i++) {
            Map<String, Object> stack = item(lookup.apply(i));
            result.add(stack == null ? Collections.emptyMap() : stack);
        }
        return result;
    }

    public static int slotLimit(MachineHost host, ForgeDirection dir, int slot) {
        return adjacent(host, dir).inventory()
            .limit(slot);
    }

    public static void writeSlots(MachineHost host, ForgeDirection dir, IOInputStream args, IOOutputStream out)
        throws IOException {
        writeSlots(adjacent(host, dir).inventory(), args, out);
    }

    public static int tanks(MachineHost host, ForgeDirection dir) {
        return adjacent(host, dir).tanks();
    }

    public static FluidStack fluidAt(MachineHost host, ForgeDirection dir, int tank) {
        FluidStack fluid = adjacent(host, dir).tank()
            .info(tank).fluid;
        return Fluids.empty(fluid) ? null : fluid.copy();
    }

    public static int tankCapacity(MachineHost host, ForgeDirection dir, int tank) {
        return adjacent(host, dir).tank()
            .info(tank).capacity;
    }

    public static void writeTanks(MachineHost host, ForgeDirection dir, IOInputStream args, IOOutputStream out)
        throws IOException {
        writeTanks(adjacent(host, dir).tank(), args, out);
    }

    public static int take(MachineHost host, ForgeDirection dir, int fromSlot, int selectedSlot, int count) {
        Items.Port cargo = Items.internal(host.robotCargo());
        return Items.transfer(
            adjacent(host, dir).items(fromSlot == Items.ANY),
            fromSlot,
            Collections.singletonList(cargo),
            Items.ANY,
            check(selectedSlot, cargo.size()),
            count,
            stack -> returnToRobot(host, stack));
    }

    public static int takeFromSlot(MachineHost host, ForgeDirection dir, int fromSlot, int selectedSlot, int count) {
        if (fromSlot < 0) throw new IllegalArgumentException("invalid slot");
        Items.Inventory cargo = Items.internal(host.robotCargo());
        return Items.transferPhysical(
            adjacent(host, dir).inventory(),
            fromSlot,
            cargo,
            Items.ANY,
            check(selectedSlot, cargo.size()),
            count,
            stack -> returnToRobot(host, stack));
    }

    public static int drop(MachineHost host, ForgeDirection dir, int intoSlot, int selectedSlot, int count) {
        Items.Port cargo = Items.internal(host.robotCargo());
        return Items.transfer(
            Collections.singletonList(cargo),
            check(selectedSlot, cargo.size()),
            adjacent(host, dir).items(intoSlot == Items.ANY),
            intoSlot,
            0,
            count,
            stack -> returnToRobot(host, stack));
    }

    public static int dropIntoSlot(MachineHost host, ForgeDirection dir, int intoSlot, int selectedSlot, int count) {
        if (intoSlot < 0) throw new IllegalArgumentException("invalid slot");
        Items.Inventory cargo = Items.internal(host.robotCargo());
        return Items.transferPhysical(
            cargo,
            check(selectedSlot, cargo.size()),
            adjacent(host, dir).inventory(),
            intoSlot,
            0,
            count,
            stack -> returnToRobot(host, stack));
    }

    /** Unsided transfers are for the robot's own cargo and container items only. */
    public static int move(MachineHost host, IInventory source, int fromSlot, IInventory target, int intoSlot,
        int count) {
        return Items.transfer(
            Collections.singletonList(Items.internal(source)),
            fromSlot,
            Collections.singletonList(Items.internal(target)),
            intoSlot,
            0,
            count,
            stack -> returnToRobot(host, stack));
    }

    private static void returnToRobot(MachineHost host, ItemStack stack) {
        Items.Inventory cargo = Items.internal(host.robotCargo());
        for (int i = 0; i < cargo.size() && stack.stackSize > 0; i++) {
            stack.stackSize -= cargo.insert(i, stack.copy(), false);
        }
        if (stack.stackSize > 0 && !Items.drop(host.world(), host.x(), host.y(), host.z(), stack)) {
            throw new IllegalStateException("cannot return unaccepted items to robot");
        }
    }

    public static int drain(MachineHost host, ForgeDirection dir, IFluidTank target, int amount) {
        return Fluids
            .transfer(adjacent(host, dir).fluids(true), Collections.singletonList(new Fluids.Tank(target)), amount, -1);
    }

    public static int fill(MachineHost host, ForgeDirection dir, IFluidTank source, int amount) {
        return Fluids
            .transfer(Collections.singletonList(new Fluids.Tank(source)), adjacent(host, dir).fluids(true), amount, -1);
    }
}
