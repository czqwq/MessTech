package com.refinedmods.refinedstorage.legacy;

import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/** Physical slots always precede the upgrade slots; filter templates have no inventory index. */
final class RSSlots {

    private RSSlots() {}

    static int normal(String id) {
        return switch (id) {
            case "disk_drive" -> 8;
            case "disk_interface" -> 6;
            case "portable_grid", "creative_portable_grid", "network_transmitter" -> 1;
            case "pattern_grid" -> 2;
            case "autocrafter", "crafting_grid" -> 9;
            case "interface" -> 18;
            case "security_manager" -> 19;
            default -> 0;
        };
    }

    static int upgrades(String id) {
        return switch (id) {
            case "importer", "exporter", "constructor", "destructor", "wireless_transmitter", "disk_interface", "autocrafter" -> 4;
            case "interface" -> 1;
            default -> 0;
        };
    }

    static int filters(String id) {
        return switch (id) {
            case "storage_monitor", "detector" -> 1;
            case "importer", "exporter", "constructor", "destructor", "interface", "disk_drive", "disk_interface", "external_storage", "relay" -> 9;
            default -> RSContent.isStorageBlock(id) ? 9 : 0;
        };
    }

    static int limit(String id, int index) {
        if (index >= normal(id)) return 1;
        return switch (id) {
            case "crafting_grid", "interface" -> 64;
            case "pattern_grid" -> index == 0 ? 64 : 1;
            default -> 1;
        };
    }

    static boolean accepts(RSNode node, int slot, ItemStack stack) {
        if (stack == null || stack.getItem() == null || slot < 0 || slot >= node.getSizeInventory()) return false;
        String item = RSContent.id(stack);
        if (slot >= node.slots()) {
            int limit = upgradeLimit(node.id, item);
            if (limit == 0) return false;
            for (int i = node.slots(); i < node.getSizeInventory(); ++i) {
                if (i == slot) continue;
                String other = RSContent.id(node.getStackInSlot(i));
                if (item.equals(other) && --limit == 0) return false;
                if (harvestUpgrade(item) && harvestUpgrade(other)) return false;
            }
            return true;
        }
        return switch (node.id) {
            case "disk_drive", "portable_grid", "creative_portable_grid" -> RSContent.isDisk(item);
            case "disk_interface" -> slot < 3 && RSContent.isDisk(item);
            case "interface" -> slot >= 9;
            case "crafting_grid" -> true;
            case "pattern_grid" -> "pattern".equals(item) && RSPattern.encoded(stack) == (slot == 1);
            case "autocrafter" -> "pattern".equals(item) && RSPattern.encoded(stack);
            case "network_transmitter" -> "network_card".equals(item) && RSWireless.bound(stack);
            case "security_manager" -> RSAccess.validCard(stack, slot == 18);
            default -> false;
        };
    }

    private static boolean harvestUpgrade(String item) {
        return item.startsWith("fortune_") || "silk_touch_upgrade".equals(item);
    }

    // AbstractModInitializer.registerUpgradeMappings in the source snapshot.
    static int upgradeLimit(String machine, String upgrade) {
        return switch (upgrade) {
            case "speed_upgrade" -> switch (machine) {
                    case "importer", "exporter", "destructor", "constructor", "disk_interface", "autocrafter" -> 4;
                    default -> 0;
                };
            case "stack_upgrade" -> switch (machine) {
                    case "importer", "exporter", "constructor", "disk_interface" -> 1;
                    default -> 0;
                };
            case "regulator_upgrade" -> ("importer".equals(machine) || "exporter".equals(machine)) ? 4 : 0;
            case "autocrafting_upgrade" -> switch (machine) {
                    case "exporter", "constructor", "interface" -> 1;
                    default -> 0;
                };
            case "silk_touch_upgrade", "fortune_1_upgrade", "fortune_2_upgrade", "fortune_3_upgrade" -> "destructor"
                .equals(machine) ? 1 : 0;
            case "range_upgrade" -> "wireless_transmitter".equals(machine) ? 4 : 0;
            case "creative_range_upgrade" -> "wireless_transmitter".equals(machine) ? 1 : 0;
            default -> 0;
        };
    }
}
