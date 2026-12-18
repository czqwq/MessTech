package com.MessTech.common.ae2;

import static gregtech.api.enums.TierEU.RECIPE_UEV;
import static gregtech.api.recipe.RecipeMaps.compressorRecipes;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;
import static gregtech.api.util.GTRecipeConstants.COMPRESSION_TIER;

import net.minecraft.item.ItemStack;

import com.MessTech.common.items.MTItems;

import appeng.api.AEApi;
import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Mods;
import gregtech.api.util.GTUtility;

/** HIP compressor recipes for the AE2 singularity-based infinite disks. */
public final class MTInfiniteDiskRecipes {

    private MTInfiniteDiskRecipes() {}

    public static void load() {
        ItemStack itemSingularity = AEApi.instance()
            .definitions()
            .items()
            .cellSingularity()
            .maybeStack(1)
            .orNull();
        net.minecraft.item.Item fluidItem = Mods.AE2FluidCraft.isModLoaded()
            ? GameRegistry.findItem(Mods.AE2FluidCraft.ID, "fluid_storage.singularity")
            : null;
        ItemStack fluidSingularity = fluidItem == null ? null : new ItemStack(fluidItem);
        add(itemSingularity, new ItemStack(MTItems.meInfiniteItemDisk));
        add(fluidSingularity, new ItemStack(MTItems.meInfiniteFluidDisk));
    }

    private static void add(ItemStack singularity, ItemStack output) {
        if (singularity == null || singularity.getItem() == null) return;
        GTValues.RA.stdBuilder()
            .itemInputsUnsafe(GTUtility.copyAmountUnsafe(64, singularity))
            .itemOutputs(output)
            .duration(32_500 * SECONDS)
            .eut(RECIPE_UEV)
            .metadata(COMPRESSION_TIER, 1)
            .addTo(compressorRecipes);
    }
}
