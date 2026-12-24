package com.refinedmods.refinedstorage.legacy.craft.patterns;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.world.World;

import com.refinedmods.refinedstorage.api.autocrafting.Ingredient;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.legacy.RSKey;

/** Forge 1.7.10 counterpart of common.autocrafting.PatternResolver. */
public final class PatternRecipes {

    private PatternRecipes() {}

    public static List<String> availableTags(RSKey key) {
        return PatternAlternatives.availableTags(key);
    }

    public static PatternLayout resolve(PatternData data, World world) {
        return resolveWith(data, inputs -> find(world, inputs, true));
    }

    static PatternLayout resolveWith(PatternData data, Function<ResourceAmount[], Craft> recipe) {
        if (data.processing()) {
            // External outputs are goods the network has to receive from the machine.
            return PatternLayout.external(ingredients(data, recipe, null), merge(data.outputs()));
        }
        Craft craft = recipe.apply(data.inputs());
        // The output in the item tag is a display hint and a stale recipe check. Never execute it directly.
        if (craft == null || !craft.output()
            .equals(data.outputs()[0])) return null;
        return PatternLayout.internal(ingredients(data, recipe, craft), List.of(craft.output()), craft.returns());
    }

    private static List<Ingredient> ingredients(PatternData data, Function<ResourceAmount[], Craft> recipe,
        Craft craft) {
        Map<List<ResourceKey>, Long> totals = new LinkedHashMap<>();
        PatternAlternatives alternatives = data.fuzzy() || data.processing()
            ? new PatternAlternatives(recipe, data.inputs(), craft)
            : null;
        for (int i = 0; i < data.inputs().length; ++i) {
            ResourceAmount input = data.inputs()[i];
            if (input == null) continue;
            List<ResourceKey> choices = alternatives == null ? List.of(input.resource())
                : alternatives.forSlot(i, data.tags()[i], data.fuzzy());
            totals.merge(choices, input.amount(), Math::addExact);
        }
        List<Ingredient> result = new ArrayList<>();
        totals.forEach((choices, amount) -> result.add(new Ingredient(amount, choices)));
        return result;
    }

    /** One entry per resource. In particular a returned stack may only count towards one external output target. */
    public static List<ResourceAmount> merge(ResourceAmount[] slots) {
        Map<ResourceKey, Long> totals = new LinkedHashMap<>();
        for (ResourceAmount amount : slots) {
            if (amount != null) totals.merge(amount.resource(), amount.amount(), Math::addExact);
        }
        List<ResourceAmount> result = new ArrayList<>();
        totals.forEach((key, amount) -> result.add(new ResourceAmount(key, amount)));
        return result;
    }

    public static ResourceAmount preview(World world, ResourceAmount[] inputs) {
        Craft craft = find(world, inputs, false);
        return craft == null ? null : craft.output();
    }

    private static Craft find(World world, ResourceAmount[] slots, boolean resolveReturns) {
        if (world == null || world.isRemote || slots.length != PatternData.CRAFTING_SLOTS) return null;
        InventoryCrafting matrix = new InventoryCrafting(new Container() {

            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return false;
            }
        }, 3, 3);
        for (int i = 0; i < slots.length; ++i) {
            if (slots[i] == null) continue;
            RSKey input = (RSKey) slots[i].resource();
            if (input.isFluid() || slots[i].amount() != 1) return null;
            matrix.setInventorySlotContents(i, input.item(1));
        }
        // Includes vanilla repairs, mod recipe ordering, dynamic results and recipes that retain input NBT.
        ItemStack result = CraftingManager.getInstance()
            .findMatchingRecipe(matrix, world);
        if (result == null || result.stackSize <= 0) return null;
        RSKey output = RSKey.of(result);
        if (!PatternData.safe(output)) return null;
        ResourceAmount[] leftovers = new ResourceAmount[slots.length];
        for (int i = 0; i < slots.length; ++i) {
            ItemStack consumed = matrix.getStackInSlot(i);
            if (consumed == null) {
                if (slots[i] != null) return null;
                continue;
            }
            // An input mutating recipe cannot be replayed by an immutable upstream pattern layout.
            if (slots[i] == null || consumed.stackSize != 1 || !((RSKey) slots[i].resource()).sameItem(consumed)) {
                return null;
            }
            // Container hooks can roll wear or play a break sound. Only resolve them for an installed pattern.
            if (!resolveReturns) continue;
            ItemStack remainder = remainder(consumed);
            if (remainder != null) {
                RSKey key = RSKey.of(remainder);
                if (!PatternData.safe(key)) return null;
                leftovers[i] = new ResourceAmount(key, remainder.stackSize);
            }
        }
        return new Craft(new ResourceAmount(output, result.stackSize), merge(leftovers));
    }

    // SlotCrafting.onPickupFromSlot uses Forge's stack-sensitive container hooks. A GT tool can return
    // itself with updated wear/energy, a broken tool can disappear and a filled bucket returns an empty one.
    static ItemStack remainder(ItemStack input) {
        ItemStack copy = input.copy();
        copy.stackSize = 1;
        if (!copy.getItem()
            .hasContainerItem(copy)) return null;
        ItemStack result = copy.getItem()
            .getContainerItem(copy);
        if (result == null || result.stackSize <= 0) return null;
        if (result.isItemStackDamageable() && result.getItemDamage() > result.getMaxDamage()) return null;
        return result.copy();
    }

    record Craft(ResourceAmount output, List<ResourceAmount> returns) {}
}
