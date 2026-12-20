package com.refinedmods.refinedstorage.legacy.network;

import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;

/** The shared side and color rules used both by cable meshes and server-side discovery. */
final class NetworkFaces {

    private NetworkFaces() {}

    static boolean accepts(String id, int facing, ForgeDirection side, String neighbor) {
        return switch (id) {
            case "grid", "crafting_grid", "pattern_grid", "disk_drive", "disk_interface", "storage_monitor", "autocrafter_manager", "autocrafting_monitor", "importer", "exporter", "external_storage", "constructor", "destructor" -> facing
                != side.ordinal();
            // The directed devices store the side they are attached to.
            case "wireless_transmitter" -> facing == side.ordinal();
            case "detector" -> facing != side.getOpposite()
                .ordinal();
            case "security_manager" -> side != ForgeDirection.UP;
            case "autocrafter" -> facing != side.ordinal() || "autocrafter".equals(neighbor);
            case "machine_casing", "portable_grid", "creative_portable_grid", "" -> false;
            default -> true;
        };
    }

    static boolean colorsMatch(String first, int firstColor, String second, int secondColor) {
        return firstColor == secondColor || wildcard(first, firstColor) || wildcard(second, secondColor);
    }

    // Most colored blocks override ColorableBlock.canAlwaysConnect to make their tint cosmetic.
    // Cables, attachments, antennas and relays instead allow their default color to bridge other colors.
    private static boolean wildcard(String id, int color) {
        if (RSContent.isCableLike(id)) return color == 7;
        return color == 3 || (!"wireless_transmitter".equals(id) && !"relay".equals(id));
    }
}
