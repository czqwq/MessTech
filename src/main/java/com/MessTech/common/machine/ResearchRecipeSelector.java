package com.MessTech.common.machine;

import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;

/** Keeps the existing research order as a fallback without reordering TecTech's global recipe list. */
final class ResearchRecipeSelector {

    private ResearchRecipeSelector() {}

    static <T> T select(Iterable<T> recipes, ItemStack filter, Predicate<T> acceptsInput,
        Function<T, ItemStack> output) {
        T first = null;
        T sameItem = null;
        for (T recipe : recipes) {
            if (!acceptsInput.test(recipe)) continue;
            if (filter == null) return recipe;
            if (first == null) first = recipe;
            ItemStack result = output.apply(recipe);
            if (result == null || !filter.isItemEqual(result)) continue;
            if (ItemStack.areItemStackTagsEqual(filter, result)) return recipe;
            // NEI may decorate a preview stack with additional tags.
            if (sameItem == null) sameItem = recipe;
        }
        return sameItem == null ? first : sameItem;
    }
}
