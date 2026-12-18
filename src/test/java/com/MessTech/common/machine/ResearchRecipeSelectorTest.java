package com.MessTech.common.machine;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class ResearchRecipeSelectorTest {

    private final Item outputs = new Item().setHasSubtypes(true);
    private final ItemStack original = new ItemStack(outputs, 1, 0);
    private final ItemStack aic = new ItemStack(outputs, 1, 1);
    private final List<ItemStack> recipes = List.of(original, aic);

    @Test
    public void ghostSelectsTheProductOfAMatchingResearchItem() {
        assertSame(aic, ResearchRecipeSelector.select(recipes, new ItemStack(outputs, 64, 1), r -> true, r -> r));
        assertSame(original, ResearchRecipeSelector.select(recipes, aic, r -> r == original, r -> r));
        assertNull(ResearchRecipeSelector.select(recipes, aic, r -> false, r -> r));
    }

    @Test
    public void emptyOrUnrelatedMarkerKeepsRegistrationOrder() {
        assertSame(original, ResearchRecipeSelector.select(recipes, null, r -> true, r -> r));
        assertSame(original, ResearchRecipeSelector.select(recipes, new ItemStack(new Item()), r -> true, r -> r));
    }

    @Test
    public void exactTagsWinButPreviewDecorationsDoNotHideTheProduct() {
        ItemStack tagged = aic.copy();
        tagged.setTagCompound(new NBTTagCompound());
        tagged.getTagCompound()
            .setString("variant", "other");
        assertSame(
            tagged,
            ResearchRecipeSelector.select(List.of(original, aic, tagged), tagged.copy(), r -> true, r -> r));
        assertSame(aic, ResearchRecipeSelector.select(recipes, tagged, r -> true, r -> r));
    }
}
