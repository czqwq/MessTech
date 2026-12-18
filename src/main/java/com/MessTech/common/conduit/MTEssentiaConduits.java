package com.MessTech.common.conduit;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTUtility;
import thaumcraft.common.config.ConfigBlocks;

public final class MTEssentiaConduits {

    public static Item item;

    private MTEssentiaConduits() {}

    public static boolean enabled() {
        return Loader.isModLoaded("EnderIO") && Loader.isModLoaded("Thaumcraft");
    }

    public static void preInit() {
        if (!enabled()) return;
        item = new MTItemEnderEssentiaConduit();
        GameRegistry.registerItem(item, "enderEssentiaConduit");
    }

    public static void recipes() {
        if (item == null) return;
        GTValues.RA.stdBuilder()
            .itemInputs(
                new ItemStack(ConfigBlocks.blockTube, 4, 0),
                new ItemStack(crazypants.enderio.EnderIO.itemLiquidConduit, 1, 2),
                GTUtility.getIntegratedCircuit(4))
            .itemOutputs(new ItemStack(item))
            .duration(10 * 20)
            .eut(TierEU.RECIPE_HV)
            .addTo(RecipeMaps.assemblerRecipes);
    }
}
