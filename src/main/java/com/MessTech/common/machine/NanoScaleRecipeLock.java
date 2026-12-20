package com.MessTech.common.machine;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.MessTech.common.recipe.MTRecipeMaps;

import gregtech.api.enums.GTValues;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.recipe.metadata.BoardProcessingModuleFluidKey;
import gregtech.api.recipe.metadata.NanochipAssemblyMatrixTierKey;
import gregtech.api.util.GTRecipe;

/** One binding per pool. Only the recipe is locked, so input alternatives and chance consumption remain live. */
final class NanoScaleRecipeLock {

    private final NBTTagCompound identity;
    private GTRecipe bound;
    private int searchedSize = -1;

    NanoScaleRecipeLock(RecipeMap<?> map, GTRecipe recipe) {
        this.identity = describe(map, recipe);
        this.bound = recipe;
    }

    NanoScaleRecipeLock(NBTTagCompound saved) {
        identity = (NBTTagCompound) saved.copy();
        // An older SingleRecipeCheck also recorded the particular ingredients paid on the first run.
        identity.removeTag("itemCost");
        identity.removeTag("fluidCost");
    }

    NBTTagCompound save() {
        return (NBTTagCompound) identity.copy();
    }

    /** The fake pages are registered after world load and deliberately excluded from findRecipeQuery(). */
    GTRecipe resolve(RecipeMap<?> map) {
        if (bound != null) return bound;
        Collection<Collection<GTRecipe>> categories = map.getBackend()
            .getRecipeCategoryMap()
            .values();
        int size = 0;
        for (Collection<GTRecipe> category : categories) size += category.size();
        if (size == searchedSize) return null;
        searchedSize = size;
        for (Collection<GTRecipe> recipes : categories) {
            for (GTRecipe recipe : recipes) {
                // Assembly Matrix has both display-only alternatives and executable permutations.
                if (recipe.mFakeRecipe && map != MTRecipeMaps.oneStepCircuitPoolRecipes) continue;
                if (recipe.mEUt != identity.getInteger("eut") || recipe.mDuration != identity.getInteger("duration"))
                    continue;
                if (sameRecipe(identity, describe(map, recipe))) {
                    bound = recipe;
                    return bound;
                }
            }
        }
        // Keep an unresolved binding until explicitly unlocked. Never silently pick another recipe.
        return bound;
    }

    private static NBTTagCompound describe(RecipeMap<?> map, GTRecipe recipe) {
        // Reuse GT's stack serialization, including the zero-count selector, NBT and int-sized amounts.
        NBTTagCompound tag = SingleRecipeCheck.builder(map)
            .setRecipe(recipe)
            .setBefore(GTValues.emptyItemStackArray, GTValues.emptyFluidStackArray)
            .setAfter(GTValues.emptyItemStackArray, GTValues.emptyFluidStackArray)
            .build()
            .writeToNBT();
        tag.removeTag("itemCost");
        tag.removeTag("fluidCost");
        Integer bath = recipe.getMetadata(BoardProcessingModuleFluidKey.INSTANCE);
        Integer tier = recipe.getMetadata(NanochipAssemblyMatrixTierKey.INSTANCE);
        if (bath != null) tag.setInteger("bath", bath);
        if (tier != null) tag.setInteger("matrixTier", tier);
        return tag;
    }

    static boolean sameRecipe(NBTTagCompound saved, NBTTagCompound candidate) {
        if (saved.equals(candidate)) return true;
        // The one-step pool sorts by localized display name. Ignore ordering only for unconditional inputs.
        if (saved.hasKey("inputChances") || saved.hasKey("fluidInputChances")) return false;
        if (!saved.getString("recipemap")
            .equals(candidate.getString("recipemap"))
            || !saved.getTagList("outputs", 10)
                .equals(candidate.getTagList("outputs", 10)))
            return false;
        NBTTagCompound a = (NBTTagCompound) saved.copy();
        NBTTagCompound b = (NBTTagCompound) candidate.copy();
        for (String key : new String[] { "inputs", "fInputs" }) {
            if (!counts(a.getTagList(key, 10)).equals(counts(b.getTagList(key, 10)))) return false;
            a.removeTag(key);
            b.removeTag(key);
        }
        return a.equals(b);
    }

    private static Map<NBTTagCompound, Integer> counts(NBTTagList stacks) {
        Map<NBTTagCompound, Integer> result = new HashMap<>();
        for (int i = 0; i < stacks.tagCount(); i++) result.merge(stacks.getCompoundTagAt(i), 1, Integer::sum);
        return result;
    }
}
