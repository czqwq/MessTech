/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import li.cil.oc.api.Items;
import li.cil.oc.api.detail.ItemInfo;

/** OC1 upgrades supported in an OC2 expansion slot. Keep the public filter usable without the OC classes. */
public final class NativeUpgrades {

    private NativeUpgrades() {}

    public static boolean accepts(ItemStack stack) {
        return stack != null && stack.stackSize > 0
            && stack.getItem() != null
            && Loader.isModLoaded(OCEnvironment.MOD_ID)
            && isDatabase(stack);
    }

    @Optional.Method(modid = OCEnvironment.MOD_ID)
    private static boolean isDatabase(ItemStack stack) {
        ItemInfo info = Items.get(stack);
        return info != null && databaseName(info.name());
    }

    static boolean databaseName(String name) {
        return "databaseUpgrade1".equals(name) || "databaseUpgrade2".equals(name) || "databaseUpgrade3".equals(name);
    }
}
