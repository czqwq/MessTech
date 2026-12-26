package com.refinedmods.refinedstorage.legacy;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.automation.RSInterfaceNode;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.power.RSPoweredBlockItem;
import com.refinedmods.refinedstorage.legacy.power.RSPoweredItem;
import com.refinedmods.refinedstorage.legacy.power.RSPoweredNode;

import cpw.mods.fml.common.registry.GameRegistry;

/**
 * Registry names follow the upstream ContentIds. A wool color is state on the node instead of sixteen
 * separate block ids per device, preserving the block budget of 1.7.10 packs.
 */
public final class RSContent {

    private static final Map<String, RSBlock> BLOCKS = new LinkedHashMap<>();
    private static final Map<String, Item> ITEMS = new LinkedHashMap<>();

    private RSContent() {}

    static void register() {
        for (String id : new String[] { "controller", "creative_controller", "cable", "importer", "exporter",
            "external_storage", "constructor", "destructor", "wireless_transmitter", "disk_drive", "grid",
            "crafting_grid", "pattern_grid", "portable_grid", "creative_portable_grid", "detector", "interface",
            "machine_casing", "storage_monitor", "network_transmitter", "network_receiver", "security_manager", "relay",
            "disk_interface", "autocrafter", "autocrafter_manager", "autocrafting_monitor", "exposer" }) {
            registerBlock(id);
        }
        for (String id : new String[] { "quartz_enriched_iron", "quartz_enriched_copper", "silicon",
            "processor_binding", "wrench", "raw_basic_processor", "basic_processor", "raw_improved_processor",
            "improved_processor", "raw_advanced_processor", "advanced_processor", "construction_core",
            "destruction_core", "storage_housing" }) {
            registerItem(id);
        }
        for (String tier : new String[] { "1k", "4k", "16k", "64k", "creative" }) registerMedia(tier, false);
        for (String tier : new String[] { "64b", "256b", "1024b", "4096b", "creative" }) registerMedia(tier, true);
        for (String id : new String[] { "upgrade", "speed_upgrade", "stack_upgrade", "fortune_1_upgrade",
            "fortune_2_upgrade", "fortune_3_upgrade", "silk_touch_upgrade", "regulator_upgrade", "range_upgrade",
            "creative_range_upgrade", "autocrafting_upgrade", "wireless_grid", "creative_wireless_grid",
            "configuration_card", "network_card", "security_card", "fallback_security_card", "pattern",
            "wireless_autocrafting_monitor", "creative_wireless_autocrafting_monitor", "debug_stick" }) {
            registerItem(id);
        }
        GameRegistry.registerTileEntity(RSNode.class, RefinedStorage.MODID + ":node");
        GameRegistry.registerTileEntity(RSPoweredNode.class, RefinedStorage.MODID + ":energy");
        GameRegistry.registerTileEntity(RSInterfaceNode.class, RefinedStorage.MODID + ":interface");
        GameRegistry.registerTileEntity(RSMonitorNode.class, RefinedStorage.MODID + ":storage_monitor");
    }

    private static void registerMedia(String tier, boolean fluid) {
        String prefix = tier + (fluid ? "_fluid_storage_" : "_storage_");
        registerBlock(prefix + "block");
        if (!tier.equals("creative")) registerItem(prefix + "part");
        registerItem(prefix + "disk");
    }

    private static void registerBlock(String id) {
        RSBlock block = new RSBlock(id);
        Class<? extends ItemBlock> itemClass = isController(id) || isPortable(id) ? RSPoweredBlockItem.class
            : RSBlockItem.class;
        GameRegistry.registerBlock(block, itemClass, id);
        BLOCKS.put(id, block);
        ITEMS.put(id, Item.getItemFromBlock(block));
    }

    private static void registerItem(String id) {
        RSItem item = isWireless(id) ? new RSPoweredItem(id) : new RSItem(id);
        GameRegistry.registerItem(item, id);
        ITEMS.put(id, item);
    }

    public static Collection<RSBlock> blocks() {
        return Collections.unmodifiableCollection(BLOCKS.values());
    }

    public static RSBlock block(String id) {
        return BLOCKS.get(id);
    }

    public static Item item(String id) {
        return ITEMS.get(id);
    }

    public static ItemStack portableDisk(ItemStack stack) {
        return RSMenu.disk(stack);
    }

    public static ItemStack stack(String id, int count) {
        Item item = item(id);
        if (item == null) throw new IllegalArgumentException("Unregistered Refined Storage item " + id);
        return new ItemStack(item, count, 0);
    }

    public static String id(ItemStack stack) {
        if (stack == null) return "";
        if (stack.getItem() instanceof RSItem item) return item.id;
        if (stack.getItem() instanceof RSBlockItem item) return item.id;
        return "";
    }

    public static boolean isController(String id) {
        return "controller".equals(id) || "creative_controller".equals(id);
    }

    public static boolean isPortable(String id) {
        return "portable_grid".equals(id) || "creative_portable_grid".equals(id);
    }

    public static boolean isWireless(String id) {
        return "wireless_grid".equals(id) || "creative_wireless_grid".equals(id)
            || "wireless_autocrafting_monitor".equals(id)
            || "creative_wireless_autocrafting_monitor".equals(id);
    }

    public static boolean isDisk(String id) {
        return id != null && id.endsWith("_storage_disk");
    }

    public static boolean isStorageBlock(String id) {
        return id != null && id.endsWith("_storage_block");
    }

    public static boolean isCableLike(String id) {
        return switch (id) {
            case "cable", "importer", "exporter", "external_storage", "constructor", "destructor" -> true;
            default -> false;
        };
    }

    public static boolean colorable(String id) {
        return switch (id) {
            case "grid", "crafting_grid", "pattern_grid", "detector", "wireless_transmitter", "network_transmitter", "network_receiver", "security_manager", "relay", "disk_interface", "autocrafter", "autocrafter_manager", "autocrafting_monitor" -> true;
            default -> isCableLike(id) || isController(id);
        };
    }

    public static int defaultColor(String id) {
        return isCableLike(id) ? 7 : 3;
    }
}
