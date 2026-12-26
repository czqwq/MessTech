package com.MessTech.common.machine.mega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MegaOutputTest {

    @Test
    public void scalingKeepsLargeStacksAndCopiesAllTags() {
        ItemStack seed = new ItemStack(new Item(), 64, 4);
        seed.setTagCompound(new NBTTagCompound());
        seed.getTagCompound()
            .setByte("growth", (byte) 31);
        ItemStack[] sample = { seed, new ItemStack(new Item(), 4096, 2) };
        assertEquals(Integer.MAX_VALUE / 4096, MegaOutput.limit(sample, Integer.MAX_VALUE));
        assertEquals(12, MegaOutput.limit(sample, 12));
        ItemStack[] grown = MegaOutput.scale(sample, 256);
        assertEquals(16384, grown[0].stackSize);
        assertEquals(1048576, grown[1].stackSize);
        assertEquals(4, grown[0].getItemDamage());
        assertNotSame(seed.getTagCompound(), grown[0].getTagCompound());
        assertEquals(
            31,
            grown[0].getTagCompound()
                .getByte("growth"));
        grown[0].getTagCompound()
            .setByte("growth", (byte) 1);
        assertEquals(
            31,
            seed.getTagCompound()
                .getByte("growth"));
        assertEquals(64, seed.stackSize);
    }

    @Test
    public void largestProductBoundsEveryParallelBeforeMultiplication() {
        ItemStack[] sample = { new ItemStack(new Item(), 7, 0), new ItemStack(new Item(), 1 << 29, 0) };
        int limit = MegaOutput.limit(sample, Integer.MAX_VALUE);
        assertEquals(3, limit);
        assertEquals(3 << 29, MegaOutput.scale(sample, limit)[1].stackSize);
        assertThrows(ArithmeticException.class, () -> MegaOutput.scale(sample, limit + 1));
        assertEquals(1 << 29, sample[1].stackSize);
    }

    @Test
    public void ordinaryRailBusesStayDistinctAndAnIncompleteTrackCannotRun() {
        ItemStack item = new ItemStack(new Item(), 28, 4);
        MegaRailInputs track = new MegaRailInputs();
        track.accept(item, false);
        track.accept(item.copy(), false);
        assertEquals(2, track.size());
        assertFalse(track.matches(new ItemStack[] { item, item, item }));
        assertFalse(track.matches(new ItemStack[] { new ItemStack(new Item()), item }));
    }
}
