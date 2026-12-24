package com.refinedmods.refinedstorage.legacy.recipe;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.RecipeSorter;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import com.refinedmods.refinedstorage.legacy.RSBlock;
import com.refinedmods.refinedstorage.legacy.RSBlockItem;
import com.refinedmods.refinedstorage.legacy.RSContent;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.Dyes;

/** RS2 stores each color as a separate block. The legacy port keeps the same item and changes only its color tag. */
public final class RecoloringRecipe extends ShapelessOreRecipe {

    private final Item device;
    private final int defaultColor;
    private final int color;

    static void register() {
        RecipeSorter.register(
            "refinedstorage:recoloring",
            RecoloringRecipe.class,
            RecipeSorter.Category.SHAPELESS,
            "after:forge:shapelessore");
        for (RSBlock block : RSContent.blocks()) {
            if (!RSContent.colorable(block.id) || block.id.startsWith("creative_")) continue;
            ItemStack base = RSContent.stack(block.id, 1);
            int defaultColor = RSContent.defaultColor(block.id);
            for (Dyes dye : Dyes.VALUES) {
                GameRegistry.addRecipe(
                    new RecoloringRecipe(base, defaultColor, Dyes.transformDyeIndex(dye.mIndex), dye.name()));
            }
        }
    }

    private RecoloringRecipe(ItemStack base, int defaultColor, int color, String dye) {
        // Give NEI a concrete output and a different-colored example when restoring the default.
        super(
            recolor(base, defaultColor, color),
            color == defaultColor ? recolor(base, defaultColor, (color + 1) & 15) : base,
            dye);
        this.device = base.getItem();
        this.defaultColor = defaultColor;
        this.color = color;
    }

    /** Convert Forge's dyeBlack..dyeWhite ore names to wool metadata. Reject ambiguous ore registrations. */
    public static int dyeColor(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return -1;
        int color = -1;
        for (int id : OreDictionary.getOreIDs(stack)) {
            String name = OreDictionary.getOreName(id);
            if (!name.startsWith("dye")) continue;
            Dyes dye = Dyes.get(name);
            if (!Dyes.isDyeIndex(dye.mIndex)) continue;
            int candidate = Dyes.transformDyeIndex(dye.mIndex);
            if (color != -1 && color != candidate) return -1;
            color = candidate;
        }
        return color;
    }

    @Override
    public boolean matches(InventoryCrafting matrix, World world) {
        return source(matrix) != null;
    }

    @Override
    public ItemStack getCraftingResult(InventoryCrafting matrix) {
        ItemStack input = source(matrix);
        return input == null ? null : recolor(input, defaultColor, color);
    }

    private ItemStack source(InventoryCrafting matrix) {
        // Avoid allocating ore lists for unrelated recipes, including when a dye is in the first slot.
        ItemStack input = null;
        ItemStack dye = null;
        for (int slot = 0; slot < matrix.getSizeInventory(); slot++) {
            ItemStack stack = matrix.getStackInSlot(slot);
            if (stack == null) continue;
            if (stack.getItem() instanceof RSBlockItem) {
                if (stack.getItem() != device || input != null || stack.stackSize <= 0) return null;
                input = stack;
            } else {
                if (dye != null) return null;
                dye = stack;
            }
        }
        return input != null && dyeColor(dye) == color ? input : null;
    }

    static ItemStack recolor(ItemStack input, int defaultColor, int color) {
        ItemStack result = input.copy();
        result.stackSize = 1;
        NBTTagCompound tag = result.hasTagCompound() ? result.getTagCompound() : new NBTTagCompound();
        if (color == defaultColor) tag.removeTag("Color");
        else tag.setByte("Color", (byte) color);
        result.setTagCompound(tag.hasNoTags() ? null : tag);
        return result;
    }
}
