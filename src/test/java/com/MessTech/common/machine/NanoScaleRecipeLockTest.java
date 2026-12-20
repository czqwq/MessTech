package com.MessTech.common.machine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

public class NanoScaleRecipeLockTest {

    private static NBTTagCompound stack(int id, int count) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("id", id);
        tag.setInteger("Count", count);
        return tag;
    }

    private static NBTTagList list(NBTTagCompound... stacks) {
        NBTTagList tags = new NBTTagList();
        for (NBTTagCompound tag : stacks) tags.appendTag(tag);
        return tags;
    }

    private static NBTTagCompound recipe() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("recipemap", "pool");
        tag.setTag("inputs", list(stack(7, 0), stack(1, Integer.MAX_VALUE), stack(1, Integer.MAX_VALUE)));
        tag.setTag("fInputs", list(stack(10, 1000), stack(11, 800)));
        tag.setTag("outputs", list(stack(12, 4)));
        tag.setInteger("eut", 100);
        tag.setInteger("duration", 20);
        return tag;
    }

    @Test
    public void stripsLegacyCostSnapshotWithoutChangingTheOriginal() {
        NBTTagCompound legacy = recipe();
        legacy.setTag("itemCost", list(stack(1, -2)));
        legacy.setTag("fluidCost", list(stack(10, 1)));
        NanoScaleRecipeLock lock = new NanoScaleRecipeLock(legacy);
        assertEquals(recipe(), lock.save());
        assertTrue(legacy.hasKey("itemCost"));
        lock.save()
            .removeTag("recipemap");
        assertEquals(recipe(), lock.save());
    }

    @Test
    public void localizedInputOrderCanChangeButMultiplicityCannot() {
        NBTTagCompound candidate = recipe();
        candidate.setTag("inputs", list(stack(1, Integer.MAX_VALUE), stack(7, 0), stack(1, Integer.MAX_VALUE)));
        candidate.setTag("fInputs", list(stack(11, 800), stack(10, 1000)));
        assertTrue(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
        candidate.setTag("inputs", list(stack(1, Integer.MAX_VALUE), stack(7, 0)));
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
    }

    @Test
    public void retainsZeroSizedSelectorAndFluidTags() {
        NBTTagCompound candidate = recipe();
        candidate.getTagList("inputs", 10)
            .getCompoundTagAt(0)
            .setInteger("id", 8);
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
        candidate = recipe();
        candidate.getTagList("fInputs", 10)
            .getCompoundTagAt(0)
            .setTag("Tag", stack(42, 1));
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
    }

    @Test
    public void rejectsDifferentPoolsOutputsCostsTiersAndChances() {
        for (String key : new String[] { "duration", "eut", "bath", "matrixTier" }) {
            NBTTagCompound candidate = recipe();
            candidate.setInteger(key, 2);
            assertFalse(key, NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
        }
        NBTTagCompound candidate = recipe();
        candidate.setString("recipemap", "anotherPool");
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
        candidate = recipe();
        candidate.setTag("outputs", list(stack(12, 3)));
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
        candidate = recipe();
        candidate.setIntArray("chances", new int[] { 5000 });
        assertFalse(NanoScaleRecipeLock.sameRecipe(recipe(), candidate));
    }

    @Test
    public void doesNotReorderChanceBoundInputs() {
        NBTTagCompound saved = recipe();
        saved.setIntArray("fluidInputChances", new int[] { 10000, 5000 });
        NBTTagCompound candidate = (NBTTagCompound) saved.copy();
        assertTrue(NanoScaleRecipeLock.sameRecipe(saved, candidate));
        candidate.setTag("fInputs", list(stack(11, 800), stack(10, 1000)));
        assertFalse(NanoScaleRecipeLock.sameRecipe(saved, candidate));
    }
}
