package com.MessTech.common.pattern;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import appeng.api.parts.IPatternTerminal;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTUtility;

/** Recipe selection is independent of editable terminal ingredients and quantities. */
public final class MachinePatternMetadata {

    public static final String KEY = "MessTechRecipeMap";
    public static final String CIRCUIT_KEY = "MessTechRecipeCircuit";
    public static final int NO_CIRCUIT = -1;
    public static final int UNKNOWN_CIRCUIT = -2;

    private MachinePatternMetadata() {}

    /** Controllers which bind each pattern hatch to its own recipe pool. */
    public interface PoolSelector {

        RecipeMap<?> getPatternRecipeMap(int circuit);
    }

    public interface Terminal {

        void messtech$setRecipe(NBTTagCompound recipe);

        NBTTagCompound messtech$getRecipe();
    }

    public static String recipeMap(ItemStack stack) {
        return stack == null || stack.stackTagCompound == null ? "" : stack.stackTagCompound.getString(KEY);
    }

    public static boolean valid(ItemStack stack) {
        return RecipeMap.ALL_RECIPE_MAPS.containsKey(recipeMap(stack));
    }

    public static int circuit(ItemStack pattern) {
        return pattern != null && pattern.stackTagCompound != null && pattern.stackTagCompound.hasKey(CIRCUIT_KEY, 3)
            ? pattern.stackTagCompound.getInteger(CIRCUIT_KEY)
            : UNKNOWN_CIRCUIT;
    }

    public static int ghostCircuit(ItemStack ghost) {
        return GTUtility.isAnyIntegratedCircuit(ghost) ? ghost.getItemDamage() : NO_CIRCUIT;
    }

    public static boolean circuitMatches(ItemStack pattern, ItemStack ghost) {
        int required = circuit(pattern);
        return required == NO_CIRCUIT || (required >= 0 && required < 25 && required == ghostCircuit(ghost));
    }

    public static void capture(IPatternTerminal terminal, NBTTagCompound source) {
        if (!(terminal instanceof Terminal target)) return;
        NBTTagCompound tag = new NBTTagCompound();
        String map = source.getString(KEY);
        tag.setString(KEY, RecipeMap.ALL_RECIPE_MAPS.containsKey(map) ? map : "");
        if (source.hasKey(CIRCUIT_KEY, 3)) tag.setInteger(CIRCUIT_KEY, source.getInteger(CIRCUIT_KEY));
        target.messtech$setRecipe(tag);
    }

    public static void stamp(IPatternTerminal terminal, ItemStack output) {
        if (output == null || output.stackTagCompound == null || !(terminal instanceof Terminal target)) return;
        NBTTagCompound saved = target.messtech$getRecipe();
        String map = saved.getString(KEY);
        output.stackTagCompound.removeTag(KEY);
        output.stackTagCompound.removeTag(CIRCUIT_KEY);
        if (!terminal.isCraftingRecipe() && RecipeMap.ALL_RECIPE_MAPS.containsKey(map)) {
            output.stackTagCompound.setString(KEY, map);
            if (saved.hasKey(CIRCUIT_KEY, 3))
                output.stackTagCompound.setInteger(CIRCUIT_KEY, saved.getInteger(CIRCUIT_KEY));
        }
    }
}
