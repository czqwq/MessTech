package com.colossalchest2.storage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.ShapedRecipes;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

/** Only matching square crafting and reverse recipes, never ore dictionary equivalence alone. */
public final class CompressionFamilies {

    public static final CompressionFamilies INSTANCE = new CompressionFamilies();

    private record Key(Item item, int meta) {

        static Key of(ItemStack stack) {
            return new Key(stack.getItem(), stack.getItemDamage());
        }

        ItemStack stack() {
            return new ItemStack(item, 1, meta);
        }
    }

    private record Link(Key large, Key small, int ratio) {}

    private final Map<Key, CompressionFamily> families = new HashMap<>();

    public Optional<CompressionFamily> find(ItemStack stack) {
        return stack == null || stack.hasTagCompound() ? Optional.empty()
            : Optional.ofNullable(families.get(Key.of(stack)));
    }

    private static List<?> inputs(IRecipe recipe) {
        if (recipe instanceof ShapedRecipes s && s.recipeWidth == s.recipeHeight) return Arrays.asList(s.recipeItems);
        if (recipe instanceof ShapelessRecipes s) return s.recipeItems;
        if (recipe instanceof ShapedOreRecipe s) return Arrays.asList(s.getInput());
        if (recipe instanceof ShapelessOreRecipe s) return s.getInput();
        return List.of();
    }

    private static boolean matches(Object ingredient, ItemStack type) {
        if (ingredient instanceof List<?>ores) return ores.stream()
            .anyMatch(o -> matches(o, type));
        return ingredient instanceof ItemStack stack && !stack.hasTagCompound()
            && OreDictionary.itemMatches(stack, type, false);
    }

    public void discover() {
        families.clear();
        Map<Key, List<List<?>>> squares = new HashMap<>();
        List<IRecipe> reverse = new ArrayList<>();
        for (Object object : CraftingManager.getInstance()
            .getRecipeList()) {
            if (!(object instanceof IRecipe recipe)) continue;
            List<?> in = inputs(recipe);
            if (in.isEmpty()) continue;
            ItemStack result = recipe.getRecipeOutput();
            if (result == null || result.hasTagCompound()
                || result.getItemDamage() == OreDictionary.WILDCARD_VALUE
                || result.getItem()
                    .hasContainerItem(result))
                continue;
            if (result.stackSize == 1 && (in.size() == 4 || in.size() == 9)) {
                squares.computeIfAbsent(Key.of(result), k -> new ArrayList<>())
                    .add(in);
            } else if (in.size() == 1 && (result.stackSize == 4 || result.stackSize == 9)) reverse.add(recipe);
        }
        Map<Key, Link> down = new HashMap<>();
        Map<Key, Link> up = new HashMap<>();
        Set<Key> ambiguous = new HashSet<>();
        for (IRecipe recipe : reverse) {
            ItemStack small = recipe.getRecipeOutput();
            Object input = inputs(recipe).get(0);
            for (Object candidate : input instanceof List<?>list ? list : java.util.Collections.singletonList(input)) {
                if (!(candidate instanceof ItemStack large) || large.hasTagCompound()) continue;
                Link link = new Link(Key.of(large), Key.of(small), small.stackSize);
                if (link.large.equals(link.small)) continue;
                for (List<?> grid : squares.getOrDefault(link.large, List.of())) {
                    if (grid.size() != link.ratio || !grid.stream()
                        .allMatch(i -> matches(i, small))) continue;
                    if (!down.computeIfAbsent(link.large, k -> link)
                        .equals(link)) ambiguous.add(link.large);
                    if (!up.computeIfAbsent(link.small, k -> link)
                        .equals(link)) ambiguous.add(link.small);
                }
            }
        }
        for (Key top : down.keySet()) {
            if (up.containsKey(top) || ambiguous.contains(top)) continue;
            List<ItemStack> chain = new ArrayList<>();
            Key current = top;
            while (current != null && !ambiguous.contains(current) && chain.size() < 10) {
                chain.add(current.stack());
                current = down.containsKey(current) ? down.get(current).small : null;
            }
            if (chain.size() < 2 || current != null) continue;
            long[] ratios = new long[chain.size()];
            ratios[ratios.length - 1] = 1;
            for (int i = ratios.length - 2; i >= 0; i--)
                ratios[i] = ratios[i + 1] * down.get(Key.of(chain.get(i))).ratio;
            CompressionFamily family = new CompressionFamily(chain, ratios);
            for (ItemStack stack : chain) families.put(Key.of(stack), family);
        }
    }
}
