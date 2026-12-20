/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;

/** Slot filter shared by the client and the server. No OpenComputers or Computronics classes in this path. */
public final class ComputronicsCards {

    private ComputronicsCards() {}

    // Computronics 1.9.13-GTNH, ItemOpenComputers#getEnvironment and #slot.
    static String component(int metadata) {
        return switch (metadata) {
            case 3 -> "particle";
            case 5 -> "beep";
            case 8 -> "noise";
            case 9 -> "sound";
            default -> "";
        };
    }

    public static boolean accepts(ItemStack stack) {
        return stack != null && stack.getItem() != null
            && !component(stack.getItemDamage()).isEmpty()
            && Loader.isModLoaded("OpenComputers")
            && Loader.isModLoaded("computronics")
            && stack.getItem() == GameRegistry.findItem("computronics", "computronics.ocParts");
    }
}
