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

import net.minecraft.enchantment.Enchantment;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemEnchantedBook;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidTank;
import net.minecraftforge.oredict.OreDictionary;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import li.cil.oc.Settings;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.ComputerTile;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.SystemDevice;

/** Common world I/O for the device bus, transposer, and robot modules. All calls are on the server thread. */
public final class WorldDevices {

    private static final int MAX_ENCHANTMENTS = 32;

    private WorldDevices() {}

    /** A computer sees its own hardware and, if enabled, its input power buffer on a single address. */
    public static void addComputerDevices(MachineHost host, List<RpcDevice> out) {
        if (!(host instanceof ComputerTile tile) || host.world() == null || host.world().isRemote || tile.isInvalid()) {
            return;
        }
        out.add(
            new RpcDevice(tile.deviceId(), "item_handler", BusDevices.Inventory.hardware(host, tile), "oc2:computer"));
        if (Config.computersUseEnergy() && host.energyCapacity() > 0) {
            out.add(new RpcDevice(tile.deviceId(), "energy_storage", new BusDevices.Power(host, tile), "oc2:computer"));
        }
    }

    public static void addItemDevices(MachineHost host, List<RpcDevice> out) {
        ItemDevices.attach(host, out);
    }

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

    /** External automation has no permission elevation. In restricted mode two missing owners are not a match. */
    public static boolean ownersMatch(boolean restricted, UUID controller, UUID target) {
        return !restricted || controller != null && controller.equals(target);
    }

    /** Do not serialize arbitrary item NBT. In particular this must not reveal other devices' storage identifiers. */
    public static Map<String, Object> item(ItemStack stack) {
        if (Items.empty(stack)) return null;
        // Third-party name and lore providers may lazily write NBT. Read only a disposable copy.
        stack = stack.copy();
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
            NBTTagCompound display = tag.hasKey("display", 10) ? tag.getCompoundTag("display") : new NBTTagCompound();
            if (stack.hasDisplayName()) components.put("minecraft:custom_name", label);
            if (display.hasKey("color", 99)) components.put("minecraft:dyed_color", display.getInteger("color"));
            if (tag.hasKey("RepairCost", 99)) components.put("minecraft:repair_cost", stack.getRepairCost());
            // EnchantmentHelper reads StoredEnchantments instead of ench for enchanted books.
            boolean book = stack.getItem() instanceof ItemEnchantedBook;
            String key = book ? "StoredEnchantments" : "ench";
            if (tag.hasKey(key, 9)) addEnchantments(tag.getTagList(key, 10), book, result, components);
            Integer capacity = itemCapacity(tag);
            if (capacity != null) {
                components.put(
                    "minecraft:custom_data",
                    Collections.singletonMap("oc2", Collections.singletonMap("capacity", capacity)));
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

    /** Storage and memory share the field name. Storage capacities need not be aligned to a RAM word. */
    private static Integer itemCapacity(NBTTagCompound tag) {
        if (tag.hasKey("oc2Capacity", 3)) return tag.getInteger("oc2Capacity");
        if (tag.hasKey("oc2", 10)) {
            NBTTagCompound oc2 = tag.getCompoundTag("oc2");
            if (oc2.hasKey("capacity", 3)) return oc2.getInteger("capacity");
        }
        return null;
    }

    private static void addEnchantments(NBTTagList enchantments, boolean book, Map<String, Object> result,
        Map<String, Object> components) {
        Map<Integer, Integer> entries = new LinkedHashMap<>();
        // Bound inspected entries as well as result size. Never forward a source compound or any other keys.
        int count = Math.min(MAX_ENCHANTMENTS, enchantments.tagCount());
        for (int i = 0; i < count; i++) {
            NBTTagCompound entry = enchantments.getCompoundTagAt(i);
            if (!integral(entry, "id") || !integral(entry, "lvl")) continue;
            int id = entry.getInteger("id");
            int level = entry.getInteger("lvl");
            if (id < 0 || id > Short.MAX_VALUE || level < 1 || level > Short.MAX_VALUE) continue;
            entries.put(id, level);
        }
        if (entries.isEmpty()) return;
        // OC2 can describe an unregistered numeric ID. OC1's ConverterItemStack only names registered ones.
        Map<String, Integer> levels = new LinkedHashMap<>();
        List<Map<String, Object>> descriptions = new ArrayList<>();
        boolean ids = Config.allowOCComponents && OC2.INSTANCE != null
            && Loader.isModLoaded("OpenComputers")
            && includeEnchantmentIds();
        for (Map.Entry<Integer, Integer> entry : entries.entrySet()) {
            int id = entry.getKey();
            int level = entry.getValue();
            levels.put(enchantmentKey(id), level);
            if (id >= Enchantment.enchantmentsList.length) continue;
            Enchantment enchantment = Enchantment.enchantmentsList[id];
            if (enchantment == null) continue;
            // Third-party enchantments may lack server-side translation support.
            try {
                Map<String, Object> description = new LinkedHashMap<>();
                description.put("name", bounded(enchantment.getName()));
                description.put("label", bounded(enchantment.getTranslatedName(level)));
                description.put("level", level);
                if (ids) description.put("id", id);
                descriptions.add(description);
            } catch (RuntimeException | LinkageError ignored) {
                // Keep the numeric level without failing inspection of the rest of the inventory.
            }
        }
        components.put(
            book ? "minecraft:stored_enchantments" : "minecraft:enchantments",
            Collections.singletonMap("levels", levels));
        if (!descriptions.isEmpty()) result.put("enchantments", descriptions);
    }

    @Optional.Method(modid = "OpenComputers")
    private static boolean includeEnchantmentIds() {
        try {
            Settings settings = Settings.get();
            return settings != null && settings.insertIdsInConverters();
        } catch (LinkageError ignored) {
            return false;
        }
    }

    private static boolean integral(NBTTagCompound tag, String key) {
        // ItemStack.addEnchantment writes shorts. Also accept byte/int equivalents used by modded items.
        return tag.hasKey(key, 2) || tag.hasKey(key, 3) || tag.hasKey(key, 1);
    }

    /** Vanilla 1.7.10 Enchantment IDs. Other mods have no registry names in this version. */
    private static String enchantmentKey(int id) {
        return switch (id) {
            case 0 -> "minecraft:protection";
            case 1 -> "minecraft:fire_protection";
            case 2 -> "minecraft:feather_falling";
            case 3 -> "minecraft:blast_protection";
            case 4 -> "minecraft:projectile_protection";
            case 5 -> "minecraft:respiration";
            case 6 -> "minecraft:aqua_affinity";
            case 7 -> "minecraft:thorns";
            case 16 -> "minecraft:sharpness";
            case 17 -> "minecraft:smite";
            case 18 -> "minecraft:bane_of_arthropods";
            case 19 -> "minecraft:knockback";
            case 20 -> "minecraft:fire_aspect";
            case 21 -> "minecraft:looting";
            case 32 -> "minecraft:efficiency";
            case 33 -> "minecraft:silk_touch";
            case 34 -> "minecraft:unbreaking";
            case 35 -> "minecraft:fortune";
            case 48 -> "minecraft:power";
            case 49 -> "minecraft:punch";
            case 50 -> "minecraft:flame";
            case 51 -> "minecraft:infinity";
            case 61 -> "minecraft:luck_of_the_sea";
            case 62 -> "minecraft:lure";
            default -> Integer.toString(id);
        };
    }

    private static String bounded(String text) {
        if (text == null || text.length() <= 256) return text;
        return text.substring(0, Character.isHighSurrogate(text.charAt(255)) ? 255 : 256);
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
        stack = stack.copy();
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

    public static int getSlotStackSize(MachineHost host, ForgeDirection dir, int slot) {
        return adjacent(host, dir).inventory()
            .physicalCount(slot, false);
    }

    public static int getSlotMaxStackSize(MachineHost host, ForgeDirection dir, int slot) {
        return adjacent(host, dir).inventory()
            .physicalCount(slot, true);
    }

    public static boolean setStackDisplayName(MachineHost host, ForgeDirection dir, int slot, String label) {
        return adjacent(host, dir).inventory()
            .rename(slot, label);
    }

    public static boolean store(MachineHost host, ItemStack stack, String address, int dbSlot) {
        if (Items.empty(stack)) throw new IllegalArgumentException("empty slot");
        // Never allow an OC database to unwrap a machine, media reference, or pending transposer inventory.
        if (stack.hasTagCompound() && !Content.id(stack)
            .isEmpty() && !publicItemData(stack.getTagCompound())) {
            throw new IllegalArgumentException("private OC2 item data");
        }
        return NativeDatabase.store(database(host, address), dbSlot, stack);
    }

    static boolean publicItemData(NBTTagCompound tag) {
        // Permit ordinary custom labels and public media attributes, never storage handles or device state.
        for (String key : tag.func_150296_c()) {
            switch (key) {
                case "display", "RepairCost", "ench", "Unbreakable", "oc2Capacity", "oc2Image" -> {}
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean compareStackToDatabase(MachineHost host, ItemStack stack, String address, int dbSlot,
        boolean checkNBT) {
        return NativeDatabase.compare(database(host, address), dbSlot, stack, checkNBT);
    }

    private static Object database(MachineHost host, String address) {
        if (Config.allowOCComponents && Loader.isModLoaded("OpenComputers")) {
            Object db = host.visibleDatabase(address);
            if (db != null) return db;
        }
        throw new IllegalArgumentException("no accessible database");
    }

    /** Loaded only after a live native connection has confirmed visibility and call allowance. */
    static final class NativeDatabase {

        private NativeDatabase() {}

        private static li.cil.oc.api.internal.Database checked(Object value, int slot) {
            if (!(value instanceof li.cil.oc.api.internal.Database db)) {
                throw new IllegalArgumentException("not a database");
            }
            check(slot, db.size());
            return db;
        }

        static boolean store(Object value, int slot, ItemStack stack) {
            li.cil.oc.api.internal.Database db = checked(value, slot);
            boolean replaced = db.getStackInSlot(slot) != null;
            db.setStackInSlot(slot, stack.copy());
            return replaced;
        }

        static boolean compare(Object value, int slot, ItemStack stack, boolean checkNBT) {
            ItemStack entry = checked(value, slot).getStackInSlot(slot);
            return entry != null && stack != null && compareStacks(stack, entry, checkNBT);
        }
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
        WorldAccess location = adjacent(host, dir);
        Items.Inventory cargo = location.localCargo();
        return Items.transfer(
            location.items(fromSlot == Items.ANY),
            fromSlot,
            Collections.singletonList(cargo),
            Items.ANY,
            check(selectedSlot, cargo.size()),
            count,
            stack -> returnToRobot(host, cargo, stack));
    }

    public static int takeFromSlot(MachineHost host, ForgeDirection dir, int fromSlot, int selectedSlot, int count) {
        if (fromSlot < 0) throw new IllegalArgumentException("invalid slot");
        WorldAccess location = adjacent(host, dir);
        Items.Inventory cargo = location.localCargo();
        return Items.transferPhysical(
            location.inventory(),
            fromSlot,
            cargo,
            Items.ANY,
            check(selectedSlot, cargo.size()),
            count,
            stack -> returnToRobot(host, cargo, stack));
    }

    public static int drop(MachineHost host, ForgeDirection dir, int intoSlot, int selectedSlot, int count) {
        WorldAccess location = adjacent(host, dir);
        Items.Inventory cargo = location.localCargo();
        return Items.transfer(
            Collections.singletonList(cargo),
            check(selectedSlot, cargo.size()),
            location.items(intoSlot == Items.ANY),
            intoSlot,
            0,
            count,
            stack -> returnToRobot(host, cargo, stack));
    }

    public static int dropIntoSlot(MachineHost host, ForgeDirection dir, int intoSlot, int selectedSlot, int count) {
        if (intoSlot < 0) throw new IllegalArgumentException("invalid slot");
        WorldAccess location = adjacent(host, dir);
        Items.Inventory cargo = location.localCargo();
        return Items.transferPhysical(
            cargo,
            check(selectedSlot, cargo.size()),
            location.inventory(),
            intoSlot,
            0,
            count,
            stack -> returnToRobot(host, cargo, stack));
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
            stack -> returnToRobot(host, Items.internal(host.robotCargo()), stack));
    }

    /** Both inventories must be private copies. If a rollback fails the caller discards the entire staged pair. */
    public static int moveStaged(IInventory source, int fromSlot, IInventory target, int intoSlot, int count) {
        return Items.transfer(
            Collections.singletonList(Items.internal(source)),
            fromSlot,
            Collections.singletonList(Items.internal(target)),
            intoSlot,
            0,
            count,
            stack -> { throw new IllegalStateException("staged container refused rollback"); });
    }

    private static void returnToRobot(MachineHost host, Items.Inventory cargo, ItemStack stack) {
        for (int i = 0; i < cargo.size() && stack.stackSize > 0; i++) {
            stack.stackSize -= cargo.insert(i, stack.copy(), false);
        }
        if (stack.stackSize > 0 && !Items.drop(host.world(), host.x(), host.y(), host.z(), stack)) {
            throw new IllegalStateException("cannot return unaccepted items to robot");
        }
    }

    public static int drain(MachineHost host, ForgeDirection dir, IFluidTank target, int amount) {
        WorldAccess location = adjacent(host, dir);
        return Fluids
            .transfer(location.fluids(true), Collections.singletonList(location.localTank(target)), amount, -1);
    }

    public static int fill(MachineHost host, ForgeDirection dir, IFluidTank source, int amount) {
        WorldAccess location = adjacent(host, dir);
        return Fluids
            .transfer(Collections.singletonList(location.localTank(source)), location.fluids(true), amount, -1);
    }
}
