package com.refinedmods.refinedstorage.legacy.device;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;

/**
 * Coordinates from the Refined Storage device panels. Keep the two button strips inside the GUI bounds
 * so a click beside the panel never drops a held stack and the NEI item list stays out of the way.
 */
enum DeviceLayout {

    CONTROLLER("controller", 176, 189),
    DRIVE("disk_drive", 176, 223),
    STORAGE("storage", 176, 223),
    TRANSFER("disk_interface", 210, 211),
    INTERFACE("interface", 210, 214),
    SECURITY("security_manager", 197, 154),
    LINK("network_transmitter", 176, 137),
    WIRELESS("wireless_transmitter", 210, 137),
    STATUS("wireless_transmitter", 176, 137),
    SINGLE("storage_monitor", 176, 137),
    FILTER("generic_filter", 176, 137),
    UPGRADED("generic_filter", 210, 137),
    RELAY("generic_filter", 176, 137);

    static final int LEFT = 20;
    final String texture;
    final int width;
    final int height;

    DeviceLayout(String texture, int width, int height) {
        this.texture = texture;
        this.width = width;
        this.height = height;
    }

    static DeviceLayout of(RSNode node) {
        if (RSContent.isStorageBlock(node.id)) return STORAGE;
        if (RSContent.isController(node.id)) return CONTROLLER;
        return switch (node.id) {
            case "disk_drive" -> DRIVE;
            case "disk_interface" -> TRANSFER;
            case "interface" -> INTERFACE;
            case "security_manager" -> SECURITY;
            case "network_transmitter" -> LINK;
            case "wireless_transmitter" -> WIRELESS;
            case "relay" -> RELAY;
            case "storage_monitor", "detector" -> SINGLE;
            default -> node.upgradeSlots() > 0 ? UPGRADED : node.filterSlots() > 0 ? FILTER : STATUS;
        };
    }

    int totalWidth() {
        return width + LEFT + (this == RELAY ? LEFT : 0);
    }

    int inventoryY() {
        return height - 82;
    }

    int filterX(int slot) {
        return LEFT + (this == SINGLE ? 80 : 8 + 18 * slot);
    }

    int slotX(int slot) {
        return LEFT + switch (this) {
            case DRIVE -> 61 + slot % 2 * 18;
            case TRANSFER -> slot < 3 ? 44 : 116;
            case SECURITY -> slot == 18 ? 174 : 8 + slot % 9 * 18;
            default -> 8 + slot % 9 * 18;
        };
    }

    int slotY(int slot) {
        return switch (this) {
            case DRIVE -> 54 + slot / 2 * 18;
            case TRANSFER -> 57 + slot % 3 * 18;
            case SECURITY -> slot >= 9 && slot < 18 ? 38 : 20;
            case INTERFACE -> slot < 9 ? 66 : 98;
            default -> 20;
        };
    }
}
