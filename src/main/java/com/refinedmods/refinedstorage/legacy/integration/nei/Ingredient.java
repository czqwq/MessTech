package com.refinedmods.refinedstorage.legacy.integration.nei;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import com.refinedmods.refinedstorage.legacy.RSKey;

import codechicken.nei.item.ItemFluidDisplay;
import codechicken.nei.recipe.StackInfo;

/** Convert only display stacks to mB. A real filled cell in a GT recipe remains an item. */
record Ingredient(RSKey key, long amount) {

    static Ingredient read(ItemStack stack, long itemCount) {
        if (stack == null || stack.getItem() == null) return null;
        if (StackInfo.isFluidDisplayItem(stack)) {
            FluidStack fluid = StackInfo.getFluid(stack);
            RSKey key = RSKey.of(fluid);
            if (key == null) return null;
            long amount = stack.getItem() instanceof ItemFluidDisplay display ? display.getAmountLong(stack)
                : fluid.amount;
            return new Ingredient(key, amount);
        }
        RSKey key = item(stack);
        return key == null ? null : new Ingredient(key, itemCount);
    }

    static RSKey item(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return null;
        if (stack.getItemDamage() == OreDictionary.WILDCARD_VALUE) {
            stack = stack.copy();
            stack.setItemDamage(0);
        }
        return RSKey.of(stack);
    }

    static ItemStack display(RSKey key) {
        if (key == null) return null;
        if (!key.isFluid()) return key.item(1);
        return ItemFluidDisplay.INSTANCE == null ? null
            : ItemFluidDisplay.createStack(key.fluid(FluidContainerRegistry.BUCKET_VOLUME));
    }
}
