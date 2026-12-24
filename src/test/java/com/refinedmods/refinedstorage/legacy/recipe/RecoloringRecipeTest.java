package com.refinedmods.refinedstorage.legacy.recipe;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class RecoloringRecipeTest {

    @Test
    public void dyeingReturnsOneDeviceAndPreservesPrivateStateWithoutMutatingTheInput() {
        ItemStack device = new ItemStack(new Item(), 5);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByte("Color", (byte) 14);
        tag.setLong("Energy", 42L);
        NBTTagCompound settings = new NBTTagCompound();
        settings.setInteger("Priority", 17);
        tag.setTag("Settings", settings);
        device.setTagCompound(tag);

        ItemStack result = RecoloringRecipe.recolor(device, 3, 11);
        assertSame(device.getItem(), result.getItem());
        assertEquals(1, result.stackSize);
        assertEquals(5, device.stackSize);
        assertEquals(14, tag.getByte("Color"));
        assertEquals(
            11,
            result.getTagCompound()
                .getByte("Color"));
        assertEquals(
            42L,
            result.getTagCompound()
                .getLong("Energy"));
        assertEquals(
            settings,
            result.getTagCompound()
                .getCompoundTag("Settings"));
        assertNotSame(
            settings,
            result.getTagCompound()
                .getCompoundTag("Settings"));
        ItemStack restored = RecoloringRecipe.recolor(result, 3, 3);
        assertFalse(
            restored.getTagCompound()
                .hasKey("Color"));
        assertEquals(
            settings,
            restored.getTagCompound()
                .getCompoundTag("Settings"));
        assertEquals(
            42L,
            restored.getTagCompound()
                .getLong("Energy"));
    }

    @Test
    public void defaultColorDoesNotLeaveAnEmptyTagThatWouldSplitStacks() {
        ItemStack cable = new ItemStack(new Item(), 64);
        for (int color = 0; color < 16; ++color) {
            ItemStack result = RecoloringRecipe.recolor(cable, 7, color);
            assertEquals(1, result.stackSize);
            if (color == 7) assertFalse(result.hasTagCompound());
            else assertEquals(
                color,
                result.getTagCompound()
                    .getByte("Color"));
            assertFalse(
                RecoloringRecipe.recolor(result, 7, 7)
                    .hasTagCompound());
        }
        assertFalse(cable.hasTagCompound());
    }
}
