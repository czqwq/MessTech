package com.refinedmods.refinedstorage.legacy.craft.patterns;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.legacy.RSKey;

import gregtech.api.enums.Materials;
import gregtech.api.objects.ItemData;
import gregtech.api.util.GTOreDictUnificator;

/** Ore dictionary adaptation of the optional pattern alternatives. The exact input always comes first. */
final class PatternAlternatives {

    private static final int MAX_RECIPE_CHECKS = 32;
    private static final int MAX_ORE_ENTRIES = 256;
    private final Map<RSKey, List<RSKey>> alternatives = new HashMap<>();
    private final Map<Selection, List<RSKey>> selected = new HashMap<>();
    private final List<ResourceAmount[]> combinations = new ArrayList<>();
    private final Function<ResourceAmount[], PatternRecipes.Craft> recipe;
    private final PatternRecipes.Craft craft;
    private int checksLeft = MAX_RECIPE_CHECKS;

    PatternAlternatives(Function<ResourceAmount[], PatternRecipes.Craft> recipe, ResourceAmount[] inputs,
        PatternRecipes.Craft craft) {
        this.recipe = recipe;
        this.craft = craft;
        combinations.add(inputs);
    }

    List<ResourceKey> forSlot(int slot, String tag, boolean fuzzy) {
        RSKey original = (RSKey) combinations.get(0)[slot].resource();
        if (original.isFluid() || (craft != null && checksLeft < combinations.size())) return List.of(original);
        try {
            if (craft == null && tag != null && !tag.isEmpty()) {
                if (tag.equals("=")) return List.of(original);
                Selection selection = new Selection(original, tag);
                return filter(slot, selected.computeIfAbsent(selection, PatternAlternatives::explicit));
            }
            if (!fuzzy) return List.of(original);
            return filter(slot, alternatives.computeIfAbsent(original, this::findAlternatives));
        } catch (RuntimeException ignored) {
            // Obsolete ore entries may still be present after a pack update. The original remains usable.
            return List.of(original);
        }
    }

    List<ResourceKey> filter(int slot, List<RSKey> candidates) {
        ResourceAmount input = combinations.get(0)[slot];
        List<ResourceKey> choices = new ArrayList<>();
        choices.add(input.resource());
        int previous = combinations.size();
        for (RSKey candidate : candidates) {
            if (choices.size() >= PatternData.MAX_CHOICES || (craft != null && checksLeft < previous)) break;
            if (input.amount() > candidate.limit() || choices.contains(candidate)) continue;
            if (craft == null || verifyCombinations(slot, candidate, previous)) choices.add(candidate);
        }
        return choices;
    }

    /**
     * Checking each substitution on its own would allow invalid mixtures, e.g. a recipe that requires
     * two inputs to have the same colour. Check every new permutation against the actual result and
     * container items. If the budget runs out, further slots stay exact.
     */
    private boolean verifyCombinations(int slot, RSKey candidate, int previous) {
        List<ResourceAmount[]> accepted = new ArrayList<>(previous);
        for (int i = 0; i < previous; ++i) {
            ResourceAmount[] variant = combinations.get(i)
                .clone();
            variant[slot] = new ResourceAmount(candidate, 1);
            checksLeft--;
            try {
                if (!craft.equals(recipe.apply(variant))) return false;
            } catch (RuntimeException ignored) {
                // A foreign recipe rejecting a tentative substitute does not invalidate the original.
                return false;
            }
            accepted.add(variant);
        }
        combinations.addAll(accepted);
        return true;
    }

    private static List<String> names(ItemStack source) {
        List<String> names = new ArrayList<>();
        for (int id : OreDictionary.getOreIDs(source)) {
            String name = OreDictionary.getOreName(id);
            if (PatternData.validTag(name) && !name.equals("=")) names.add(name);
        }
        names.sort(
            Comparator.comparingInt(
                (String name) -> OreDictionary.getOres(name, false)
                    .size())
                .thenComparing(Comparator.naturalOrder()));
        return names;
    }

    static List<String> availableTags(RSKey original) {
        if (original == null || original.isFluid()) return List.of();
        ItemStack source = original.item(1);
        if (!eligible(source)) return List.of();
        List<String> result = new ArrayList<>();
        for (String name : names(source)) {
            List<ItemStack> ores = OreDictionary.getOres(name, false);
            if (ores.size() > MAX_ORE_ENTRIES) break;
            for (ItemStack entry : ores) {
                if (candidate(original, entry) != null) {
                    result.add(name);
                    break;
                }
            }
        }
        return result;
    }

    private record Selection(RSKey source, String name) {}

    // Explicit tags are opt-in. The original must still be a member after a pack update. A missing
    // tag falls back to the exact ingredient, never to the broader automatic fuzzy setting.
    private static List<RSKey> explicit(Selection choice) {
        ItemStack source = choice.source.item(1);
        if (!eligible(source) || !names(source).contains(choice.name)) return List.of();
        return collect(choice.source, source, List.of(choice.name), false);
    }

    private List<RSKey> findAlternatives(RSKey original) {
        ItemStack source = original.item(1);
        if (!eligible(source)) return List.of();
        return collect(original, source, names(source), craft == null);
    }

    private static RSKey candidate(RSKey original, ItemStack entry) {
        if (entry == null || entry.getItem() == null) return null;
        ItemStack copy = entry.copy();
        copy.stackSize = 1;
        if (!eligible(copy)) return null;
        RSKey key = RSKey.of(copy);
        return original.equals(key) ? null : key;
    }

    private static List<RSKey> collect(RSKey original, ItemStack source, List<String> names, boolean requireMaterial) {
        Set<RSKey> keys = new HashSet<>();
        int remaining = MAX_ORE_ENTRIES;
        for (String name : names) {
            List<ItemStack> ores = OreDictionary.getOres(name, false);
            if (ores.size() > remaining) break;
            remaining -= ores.size();
            for (ItemStack entry : ores) {
                RSKey key = candidate(original, entry);
                if (key != null && (!requireMaterial || sameMaterial(source, key.item(1)))) keys.add(key);
            }
        }
        List<RSKey> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparing(RSKey::toString));
        return sorted;
    }

    private static boolean eligible(ItemStack stack) {
        return stack.getItemDamage() != OreDictionary.WILDCARD_VALUE && !stack.isItemStackDamageable()
            && stack.getMaxStackSize() > 1
            && !stack.hasTagCompound();
    }

    // A processing machine does not expose a universal recipe matcher. Broad ore groups like
    // "circuitAny" are not sufficient proof that two inputs are interchangeable.
    private static boolean sameMaterial(ItemStack first, ItemStack second) {
        if (GTOreDictUnificator.isBlacklisted(first) || GTOreDictUnificator.isBlacklisted(second)) return false;
        ItemData a = GTOreDictUnificator.getAssociation(first);
        ItemData b = GTOreDictUnificator.getAssociation(second);
        return a != null && b != null
            && a.mPrefix == b.mPrefix
            && a.mPrefix.isMaterialBased()
            && !a.mPrefix.skipActiveUnification()
            && a.mMaterial.mMaterial != Materials._NULL
            && a.mMaterial.mMaterial == b.mMaterial.mMaterial
            && a.mMaterial.mAmount == b.mMaterial.mAmount;
    }
}
