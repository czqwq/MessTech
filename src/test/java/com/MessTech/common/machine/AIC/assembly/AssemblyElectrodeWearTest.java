package com.MessTech.common.machine.AIC.assembly;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.MessTech.common.machine.AIC.assembly.AssemblyRun.ElectrodeWear;

public class AssemblyElectrodeWearTest {

    @Test
    public void waitsForTheOriginalNumberOfCopiesEvenWhenDamageRoundsToZero() {
        ElectrodeWear wear = new ElectrodeWear(3, 0);
        assertFalse(wear.matches(0));
        assertFalse(wear.matches(1));
        assertFalse(wear.matches(4));
        assertTrue(wear.matches(3));
    }

    @Test
    public void repeatedStepsAccumulateDamageWithoutCountingTheModulesTwice() {
        ElectrodeWear wear = new ElectrodeWear(3, 4).combine(new ElectrodeWear(3, 7));
        assertEquals(11, wear.damage());
        assertTrue(wear.matches(3));
        assertFalse(wear.matches(6));
    }

    @Test
    public void preservesLongQuantitiesWhenSavingAnUnfinishedBatch() {
        ElectrodeWear wear = new ElectrodeWear(Long.MAX_VALUE, 19);
        NBTTagCompound tag = new NBTTagCompound();
        wear.write(tag);
        assertEquals(wear, ElectrodeWear.read((NBTTagCompound) tag.copy()));
    }

    @Test
    public void legacyJobsKeepTheirPresenceCheckAcrossResaves() {
        NBTTagCompound old = new NBTTagCompound();
        old.setInteger("damage", 9);
        NBTTagCompound saved = new NBTTagCompound();
        ElectrodeWear.read(old)
            .write(saved);
        ElectrodeWear wear = ElectrodeWear.read(saved);
        assertEquals(9, wear.damage());
        assertFalse(wear.matches(0));
        assertTrue(wear.matches(1));
        assertTrue(wear.matches(3));
    }
}
