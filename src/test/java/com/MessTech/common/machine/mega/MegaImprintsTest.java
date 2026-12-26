package com.MessTech.common.machine.mega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MegaImprintsTest {

    @Test
    public void recordingConsumesOneAndRemovingOrReplacingTheControllerKeepsAllIds() {
        Item imprint = new Item();
        MegaImprints first = new MegaImprints();
        for (int id = 0; id < 512; id++) {
            ItemStack pair = new ItemStack(imprint, 2, id);
            assertTrue(first.record(id, pair));
            assertFalse(first.record(id, pair));
            assertEquals(1, pair.stackSize);
        }
        NBTTagCompound dropped = new NBTTagCompound();
        first.save(dropped);
        MegaImprints rebuilt = new MegaImprints();
        rebuilt.load(dropped);
        assertEquals(512, rebuilt.size());
        for (int id = 0; id < 512; id++) {
            ItemStack another = new ItemStack(imprint, 1, id);
            assertTrue(rebuilt.contains(id));
            assertFalse(rebuilt.record(id, another));
            assertEquals(1, another.stackSize);
        }
        ItemStack single = new ItemStack(imprint, 1, 2001);
        assertTrue(rebuilt.record(2001, single));
        assertEquals(0, single.stackSize);
        assertEquals(513, rebuilt.size());
        assertFalse(first.contains(2001));
    }

    @Test
    public void emptyInputsCannotTeachAndLoadingReplacesOldMembership() {
        MegaImprints memory = new MegaImprints();
        assertFalse(memory.record(3, null));
        assertFalse(memory.record(4, new ItemStack(new Item(), 0, 0)));
        assertEquals(0, memory.size());
        NBTTagCompound data = new NBTTagCompound();
        data.setIntArray("mtCircuitImprints", new int[] { 231, 231, 11, 12, 11 });
        memory.load(data);
        assertEquals(3, memory.size());
        memory.load(new NBTTagCompound());
        assertEquals(0, memory.size());
        memory.save(data);
        assertFalse(data.hasKey("mtCircuitImprints"));
    }
}
