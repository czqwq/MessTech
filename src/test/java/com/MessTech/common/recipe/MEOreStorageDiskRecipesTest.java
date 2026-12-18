package com.MessTech.common.recipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MEOreStorageDiskRecipesTest {

    @Test
    public void fixesDiskAndOneCardInTheThreeByThreeGrid() {
        String[] expected = { "DC       ", "D C      ", "D  C     ", "D   C    ", "D    C   ", "D     C  ",
            "D      C " };
        for (int meta = 0; meta < expected.length; meta++) {
            String[] rows = MEOreStorageDiskRecipes.pattern(meta);
            assertEquals(3, rows.length);
            for (String row : rows) assertEquals(3, row.length());
            assertEquals(expected[meta], String.join("", rows));
        }
    }

    @Test
    public void rejectsContentsAndUpgradeRecordsEvenIfTheirItemsCannotBeDecoded() {
        assertTrue(MEOreStorageDiskRecipes.safeToConsume(null));
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagCompound upgrades = new NBTTagCompound();
        tag.setTag("upgrades", upgrades);
        assertTrue(MEOreStorageDiskRecipes.safeToConsume(tag));
        upgrades.setTag("#2", new NBTTagCompound());
        assertFalse(MEOreStorageDiskRecipes.safeToConsume(tag));
        tag.removeTag("upgrades");
        tag.setTag("#0", new NBTTagCompound());
        assertFalse(MEOreStorageDiskRecipes.safeToConsume(tag));
        tag.removeTag("#0");
        tag.setShort("it", (short) 1);
        assertFalse(MEOreStorageDiskRecipes.safeToConsume(tag));
        tag.removeTag("it");
        tag.setLong("ic", 1L);
        assertFalse(MEOreStorageDiskRecipes.safeToConsume(tag));
    }
}
