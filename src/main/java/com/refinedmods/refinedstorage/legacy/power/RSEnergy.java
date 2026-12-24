package com.refinedmods.refinedstorage.legacy.power;

import static com.refinedmods.refinedstorage.legacy.power.DefaultEnergyUsage.*;

import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.config.Configuration;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.wireless.RSWirelessKeys;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;

/** Refined Storage uses integral RF. Only the IC2 input boundary needs to retain partial units. */
public final class RSEnergy {

    static final String FRACTION = "rsRemainder";
    private static final String ENERGY = "rsEnergy";
    private static final String CAPACITY = "rsCapacity";
    private static final String CATEGORY = "energy";
    private static boolean required = true;
    private static long controllerCapacity = CONTROLLER_CAPACITY;
    private static long portableCapacity = PORTABLE_GRID_CAPACITY;
    private static long wirelessCapacity = WIRELESS_GRID_CAPACITY;
    private static long monitorCapacity = WIRELESS_AUTOCRAFTING_MONITOR_CAPACITY;
    private static int portableOpen = (int) PORTABLE_GRID_OPEN;
    private static int portableInsert = (int) PORTABLE_GRID_INSERT;
    private static int portableExtract = (int) PORTABLE_GRID_EXTRACT;
    private static PowerCosts costs = new PowerCosts((category, key, fallback) -> fallback);

    private RSEnergy() {}

    public static void register(SimpleNetworkWrapper channel, int discriminator) {
        PowerDisplay.register(channel, discriminator);
    }

    public static void configure(Configuration config) {
        required = config
            .getBoolean("requireEnergy", CATEGORY, true, "Require energy for networks and portable devices.");
        controllerCapacity = capacitySetting(config, "controllerCapacity", CONTROLLER_CAPACITY);
        portableCapacity = capacitySetting(config, "portableGridCapacity", PORTABLE_GRID_CAPACITY);
        wirelessCapacity = capacitySetting(config, "wirelessGridCapacity", WIRELESS_GRID_CAPACITY);
        monitorCapacity = capacitySetting(
            config,
            "wirelessAutocraftingMonitorCapacity",
            WIRELESS_AUTOCRAFTING_MONITOR_CAPACITY);
        portableOpen = portableCost(config, "openEnergyUsage", PORTABLE_GRID_OPEN);
        portableInsert = portableCost(config, "insertEnergyUsage", PORTABLE_GRID_INSERT);
        portableExtract = portableCost(config, "extractEnergyUsage", PORTABLE_GRID_EXTRACT);
        costs = new PowerCosts(
            (category, key, fallback) -> config
                .getInt(key, category, (int) fallback, 0, Integer.MAX_VALUE, "Network energy usage in RF/t."));
    }

    private static long capacitySetting(Configuration config, String key, long defaultValue) {
        return config.getInt(key, CATEGORY, (int) defaultValue, 1, Integer.MAX_VALUE, "Energy capacity in RF.");
    }

    private static int portableCost(Configuration config, String key, long defaultValue) {
        return config
            .getInt(key, "portablegrid", (int) defaultValue, 0, Integer.MAX_VALUE, "RF per portable grid operation.");
    }

    public static int portableOpen() {
        return portableOpen;
    }

    public static int portableInsert() {
        return portableInsert;
    }

    public static int portableExtract() {
        return portableExtract;
    }

    public static boolean required() {
        return required;
    }

    public static long capacity(String id) {
        if (id == null) return 0;
        return switch (id) {
            case "controller" -> controllerCapacity;
            case "portable_grid" -> portableCapacity;
            case "wireless_grid" -> wirelessCapacity;
            case "wireless_autocrafting_monitor" -> monitorCapacity;
            case "creative_controller", "creative_portable_grid", "creative_wireless_grid", "creative_wireless_autocrafting_monitor" -> Long.MAX_VALUE;
            default -> 0;
        };
    }

    public static long capacity(RSNode node) {
        if (node == null) return 0;
        if (node instanceof RSPoweredNode powered && powered.clientCapacity > 0) return powered.clientCapacity;
        return capacity(node.id);
    }

    public static long relayOutputUsage() {
        return costs.relayOutput;
    }

    /** Called on a network or inventory change. The relay's remote side is billed by the remote network. */
    public static long usage(RSNode node) {
        if (node == null || node.id == null) return 0;
        long cost = costs.machine(node.id);
        int slots = node.slots();
        switch (node.id) {
            case "disk_drive" -> cost += occupied(node, slots) * costs.driveDisk;
            case "disk_interface" -> cost += occupied(node, slots) * costs.interfaceDisk;
            case "autocrafter" -> cost += occupied(node, slots) * costs.pattern;
            case "security_manager" -> {
                for (int i = 0; i < slots; i++) cost += costs.card(RSContent.id(node.getStackInSlot(i)));
            }
        }
        for (int i = 0; i < node.upgradeSlots(); i++) {
            cost += costs.upgrade(RSContent.id(node.getStackInSlot(slots + i)));
        }
        return cost;
    }

    private static int occupied(RSNode node, int slots) {
        int count = 0;
        for (int i = 0; i < slots; i++) {
            if (node.getStackInSlot(i) != null) count++;
        }
        return count;
    }

    private static long bounded(long stored, long capacity) {
        return capacity == Long.MAX_VALUE ? Long.MAX_VALUE : Math.max(0, Math.min(stored, capacity));
    }

    public static long energy(RSNode node) {
        return node == null ? 0 : bounded(node.energy, capacity(node));
    }

    public static long energy(ItemStack stack) {
        return stack == null ? 0 : energy(stack, capacity(RSContent.id(stack)));
    }

    private static long energy(ItemStack stack, long capacity) {
        NBTTagCompound tag = stack.getTagCompound();
        return bounded(tag == null ? 0 : tag.getLong(ENERGY), capacity);
    }

    static double remainder(NBTTagCompound tag) {
        return tag == null ? 0 : PowerConversion.fraction(tag.getDouble(FRACTION));
    }

    static void setRemainder(NBTTagCompound tag, double fraction) {
        double value = PowerConversion.fraction(fraction);
        if (value > 0) tag.setDouble(FRACTION, value);
        else tag.removeTag(FRACTION);
    }

    public static void setEnergy(ItemStack stack, long amount) {
        write(stack, amount, 0);
    }

    static void write(ItemStack stack, long amount, double fraction) {
        if (stack == null) return;
        long capacity = capacity(RSContent.id(stack));
        if (capacity == 0) return;
        long stored = bounded(amount, capacity);
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) tag = new NBTTagCompound();
        if (stored > 0 && capacity != Long.MAX_VALUE) tag.setLong(ENERGY, stored);
        else tag.removeTag(ENERGY);
        setRemainder(tag, stored < capacity ? fraction : 0);
        stack.setTagCompound(tag.hasNoTags() ? null : tag);
    }

    /** Block-item transfer intentionally copies only energy, leaving the disk/colour metadata untouched. */
    public static void readDrop(RSNode node, ItemStack stack) {
        if (capacity(node) <= 0 || stack == null
            || !RSContent.id(stack)
                .equals(node.id))
            return;
        node.energy = energy(stack);
        setRemainder(node.data, node.energy < capacity(node) ? remainder(stack.getTagCompound()) : 0);
    }

    public static void writeDrop(RSNode node, ItemStack stack) {
        if (capacity(node) <= 0 || stack == null
            || !RSContent.id(stack)
                .equals(node.id))
            return;
        write(stack, node.energy, remainder(node.data));
    }

    public static void writeClient(RSNode node, NBTTagCompound tag) {
        if (node instanceof RSPoweredNode) {
            tag.setLong(CAPACITY, capacity(node));
            tag.setBoolean("rsRequired", required);
        }
    }

    public static void readClient(RSNode node, NBTTagCompound tag) {
        if (node instanceof RSPoweredNode powered) {
            powered.clientCapacity = tag.getLong(CAPACITY);
            powered.clientRequired = tag.getBoolean("rsRequired");
        }
    }

    public static int level(RSNode node) {
        if (node == null || !node.active) return 0;
        boolean needsEnergy = node instanceof RSPoweredNode powered && powered.clientCapacity > 0
            ? powered.clientRequired
            : required;
        return needsEnergy ? PowerConversion.level(energy(node), capacity(node)) : 3;
    }

    public static boolean consume(RSNode node, long amount) {
        return use(node, amount, false);
    }

    public static boolean use(RSNode node, long amount, boolean simulate) {
        if (amount < 0) return false;
        if (!required || amount == 0) return true;
        long capacity = capacity(node);
        if (capacity == Long.MAX_VALUE) return true;
        if (capacity <= 0 || energy(node) < amount) return false;
        if (!simulate) {
            if (node.getWorldObj() != null && node.getWorldObj().isRemote) return false;
            node.energy = energy(node) - amount;
            node.markDirty();
        }
        return true;
    }

    public static boolean use(ItemStack stack, long amount, boolean simulate) {
        if (amount < 0 || stack == null || stack.stackSize != 1) return false;
        long capacity = capacity(RSContent.id(stack));
        if (capacity <= 0) return false;
        if (!required || amount == 0 || capacity == Long.MAX_VALUE) return true;
        long stored = energy(stack);
        if (stored < amount) return false;
        if (!simulate) write(stack, stored - amount, stored < capacity ? remainder(stack.getTagCompound()) : 0);
        return true;
    }

    public static void tick(RSNode node) {
        if (node instanceof RSPoweredNode powered) powered.tickPower();
    }

    public static void unload(RSNode node) {
        if (node instanceof RSPoweredNode powered) powered.unloadPower();
    }

    static int euRatio() {
        return GregTechRate.PRESENT ? GregTechRate.get() : 360;
    }

    private static final class GregTechRate {

        private static final boolean PRESENT = Loader.isModLoaded("gregtech");

        static int get() {
            return GregTechAPI.mEUtoRF;
        }
    }

    public static boolean displayRequired() {
        return PowerDisplay.required();
    }

    static boolean showBar(ItemStack stack) {
        long capacity = PowerDisplay.capacity(RSContent.id(stack));
        return displayRequired() && capacity > 0 && capacity < Long.MAX_VALUE;
    }

    static double bar(ItemStack stack) {
        long capacity = PowerDisplay.capacity(RSContent.id(stack));
        return capacity <= 0 ? 0 : 1 - (double) energy(stack, capacity) / capacity;
    }

    @SideOnly(Side.CLIENT)
    static void appendCharged(Item item, List<ItemStack> list) {
        ItemStack full = new ItemStack(item);
        if (!showBar(full)) return;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong(ENERGY, PowerDisplay.capacity(RSContent.id(full)));
        full.setTagCompound(tag);
        list.add(full);
    }

    @SideOnly(Side.CLIENT)
    static void tooltip(ItemStack stack, List<String> lines) {
        String id = RSContent.id(stack);
        long capacity = PowerDisplay.capacity(id);
        if (capacity == Long.MAX_VALUE) {
            lines.add(StatCollector.translateToLocal("refinedstorage.energy.unlimited"));
        } else if (displayRequired()) {
            long stored = energy(stack, capacity);
            lines.add(
                StatCollector.translateToLocalFormatted(
                    "refinedstorage.energy.stored",
                    stored,
                    capacity,
                    stored * 100 / Math.max(1, capacity)));
            lines.add(StatCollector.translateToLocal("refinedstorage.energy.charge"));
            PowerDisplay.Costs costs = PowerDisplay.costs(id);
            if (costs != null) {
                String key = id.equals("wireless_autocrafting_monitor") ? "monitor_cost" : "grid_cost";
                lines.add(
                    StatCollector.translateToLocalFormatted(
                        "refinedstorage.energy." + key,
                        costs.open(),
                        costs.insertOrCancel(),
                        costs.extractOrCancelAll()));
            }
        } else if (RSContent.isController(id)) {
            lines.add(StatCollector.translateToLocal("refinedstorage.energy.optional"));
        }
        RSWirelessKeys.addShortcut(id, lines);
    }
}
