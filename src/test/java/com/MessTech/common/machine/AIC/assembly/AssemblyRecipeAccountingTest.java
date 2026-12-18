package com.MessTech.common.machine.AIC.assembly;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

public class AssemblyRecipeAccountingTest {

    @Test
    public void purificationRollAppliesToBothWaterAndByproducts() {
        int success = AssemblyPurification.basisPoints(70f);
        assertEquals(7000, AssemblyPurification.combinedChance(success, 10000));
        assertEquals(700, AssemblyPurification.combinedChance(success, 1000));
        assertEquals(350, AssemblyPurification.combinedChance(success, 500));
        assertEquals(70, AssemblyPurification.combinedChance(success, 100));
        assertEquals(0, AssemblyPurification.combinedChance(0, 10000));
        assertEquals(10000, AssemblyPurification.basisPoints(100f));
    }

    @Test
    public void rejectsUnknownOrUnrepresentableSuccessRates() {
        for (float invalid : new float[] { 0f, -1f, 100.01f, 1.005f, Float.NaN, Float.POSITIVE_INFINITY })
            assertEquals(0, AssemblyPurification.basisPoints(invalid));
        assertEquals(1234, AssemblyPurification.basisPoints(12.34f));
        assertEquals(-1, AssemblyPurification.combinedChance(1234, 1));
    }

    @Test
    public void oldExoticFingerprintMayOnlyPermuteGuaranteedFluidInputs() {
        var saved = signature("b", "a", "a");
        var current = signature("a", "a", "b");
        assertTrue(AssemblyWorkflow.matchesLegacyExotic(saved, current));
        assertFalse(AssemblyWorkflow.matchesLegacyExotic(saved, signature("a", "b", "b")));
        current.setInteger("ticks", 2);
        assertFalse(AssemblyWorkflow.matchesLegacyExotic(saved, current));
        current.setInteger("ticks", 1);
        current.getTagList("orderedFluidInputs", 10)
            .getCompoundTagAt(0)
            .setInteger("Amount", 1);
        assertFalse(AssemblyWorkflow.matchesLegacyExotic(saved, current));
        current = signature("a", "a", "b");
        current.setIntArray("fluidInputChances", new int[] { 10000, 5000, 10000 });
        saved.setIntArray("fluidInputChances", new int[] { 10000, 5000, 10000 });
        assertFalse(AssemblyWorkflow.matchesLegacyExotic(saved, current));
    }

    private static NBTTagCompound signature(String... names) {
        NBTTagList fluids = new NBTTagList();
        for (String name : names) {
            NBTTagCompound fluid = new NBTTagCompound();
            fluid.setString("FluidName", name);
            fluid.setInteger("Amount", 32400);
            fluids.appendTag(fluid);
        }
        NBTTagCompound signature = new NBTTagCompound();
        signature.setTag("in", fluids.copy());
        signature.setTag("orderedFluidInputs", fluids);
        signature.setIntArray("fluidInputChances", new int[] { 10000, 10000, 10000 });
        signature.setInteger("ticks", 1);
        return signature;
    }
}
