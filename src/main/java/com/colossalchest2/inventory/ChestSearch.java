package com.colossalchest2.inventory;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.colossalchest2.storage.DeepSlot;

public final class ChestSearch {

    public static boolean matches(DeepSlot slot, String query, Function<ItemStack, String> names,
        Function<ItemStack, List<String>> tooltips) {
        String[] terms = query.toLowerCase(Locale.ROOT)
            .trim()
            .split(" +");
        if (terms[0].isEmpty()) return true;
        if (slot.isEmpty()) return false;
        ItemStack stack = slot.getPrototype();
        return Arrays.stream(terms)
            .allMatch(
                term -> Arrays.stream(term.split("\\|"))
                    .anyMatch(a -> matches(stack, a, names, tooltips)));
    }

    private static boolean matches(ItemStack stack, String term, Function<ItemStack, String> names,
        Function<ItemStack, List<String>> tooltips) {
        String id = String.valueOf(net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem()))
            .toLowerCase(Locale.ROOT);
        if (term.isEmpty()) return false;
        String needle = term.substring(1);
        return switch (term.charAt(0)) {
            case '@' -> id.split(":", 2)[0].contains(needle);
            case '#' -> tooltips.apply(stack)
                .stream()
                .anyMatch(
                    s -> s.toLowerCase(Locale.ROOT)
                        .contains(needle));
            case '$' -> Arrays.stream(OreDictionary.getOreIDs(stack))
                .anyMatch(
                    i -> OreDictionary.getOreName(i)
                        .toLowerCase(Locale.ROOT)
                        .contains(needle));
            default -> names.apply(stack)
                .toLowerCase(Locale.ROOT)
                .contains(term) || id.contains(term);
        };
    }
}
