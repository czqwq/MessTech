package com.refinedmods.refinedstorage.legacy.grid;

import net.minecraftforge.common.config.Configuration;

/** Client preferences in refinedstorage.cfg. No Minecraft client classes are loaded by preInit. */
public final class RSGridConfig {

    static boolean largeFont;
    static boolean rememberSearchQuery;
    static boolean preventSortingWhileShiftIsDown = true;
    static boolean smoothScrolling = true;

    private RSGridConfig() {}

    public static void configure(Configuration config) {
        largeFont = config.getBoolean("largeFont", "grid", false, "Use larger stack counts when they fit the slot.");
        rememberSearchQuery = config.getBoolean(
            "rememberSearchQuery",
            "grid",
            false,
            "Restore the last grid search when opening another grid during this session.");
        preventSortingWhileShiftIsDown = config
            .getBoolean("preventSortingWhileShiftIsDown", "grid", true, "Keep resources in place while holding Shift.");
        smoothScrolling = config.getBoolean(
            "smoothScrolling",
            "grid",
            true,
            "Let the scrollbar thumb follow the pointer between rows while dragging.");
    }
}
