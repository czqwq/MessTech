/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.Loader;
import li.cil.oc.api.IMC;
import li.cil.oc2.Content;

/** OC resolves both callbacks by their public static names during IMC processing. */
public final class OCWrench {

    private OCWrench() {}

    public static void initialize() {
        if (!Loader.isModLoaded(OCEnvironment.MOD_ID)) return;
        String path = OCWrench.class.getName() + ".";
        IMC.registerWrenchToolCheck(path + "isWrench");
        IMC.registerWrenchTool(path + "useWrench");
    }

    public static boolean isWrench(ItemStack stack) {
        // Other mods' wrenches may consume durability. Only handle our own maintenance-free tool here.
        return "wrench".equals(Content.id(stack));
    }

    // OC 1.7.10's IMC dispatcher uses the three coordinates, despite the newer BlockPos in its Javadoc.
    public static boolean useWrench(EntityPlayer player, int x, int y, int z, boolean changeDurability) {
        if (player == null || !isWrench(player.getHeldItem())) return false;
        if (changeDurability) player.swingItem();
        return true;
    }
}
