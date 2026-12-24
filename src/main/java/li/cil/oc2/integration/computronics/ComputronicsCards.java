/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;

/** Slot filter shared by the client and the server. No OpenComputers or Computronics classes in this path. */
public final class ComputronicsCards {

    static final int COLORFUL = 7;

    private ComputronicsCards() {}

    /** OC2's replacement for the slot synchronization performed by a native OC robot. */
    public interface ColorTarget {

        void setShellColor(int color);
    }

    static int shellColor(ItemStack stack) {
        if (stack == null || stack.getItemDamage() != COLORFUL || !stack.hasTagCompound()) return -1;
        NBTTagCompound data = stack.getTagCompound()
            .getCompoundTag("oc:data");
        return data.hasKey("computronics:color", 3) ? data.getInteger("computronics:color") : -1;
    }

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

    static String upgrade(int metadata) {
        return switch (metadata) {
            case 0 -> "camera";
            case 1 -> "chat";
            case 2 -> "radar";
            case COLORFUL -> "colors";
            case 14 -> "speech";
            default -> "";
        };
    }

    public static boolean accepts(ItemStack stack) {
        return stack != null && stack.getItem() != null && !component(stack.getItemDamage()).isEmpty() && isPart(stack);
    }

    public static boolean acceptsUpgrade(ItemStack stack) {
        return stack != null && stack.getItem() != null && !upgrade(stack.getItemDamage()).isEmpty() && isPart(stack);
    }

    private static boolean isPart(ItemStack stack) {
        return Loader.isModLoaded("OpenComputers") && Loader.isModLoaded("computronics")
            && stack.getItem() == GameRegistry.findItem("computronics", "computronics.ocParts");
    }
}
