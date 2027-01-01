package com.MessTech.common.machine.Base;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.junit.Test;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

public class MTParallelOutputsTest {

    @Test
    public void conversionKeepsUnchangedItemsNativeFluidsAndOriginalChances() {
        ItemStack metal = new ItemStack(new Item(), 3);
        ItemStack solid = new ItemStack(new Item(), 5);
        FluidStack molten = fluid(144);
        FluidStack nativeFluid = fluid(125);
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { null, metal, solid, metal },
            3,
            i -> i == 1 ? 5_000 : 10_000,
            new FluidStack[] { null, nativeFluid, fluid(999) },
            2,
            i -> i == 1 ? 5_000 : 10_000,
            2,
            stack -> stack == metal ? molten : null);

        ItemStack[] items = outputs.items(4);
        assertEquals(1, items.length);
        assertSame(solid.getItem(), items[0].getItem());
        assertNotSame(solid, items[0]);
        assertEquals(40, items[0].stackSize);
        FluidStack[] fluids = outputs.fluids(4);
        assertEquals(2, fluids.length);
        assertEquals(144 * 3 * 4, fluids[0].amount);
        assertEquals(125 * 4, fluids[1].amount);
        assertEquals(5, solid.stackSize);
        assertEquals(144, molten.amount);
        assertEquals(125, nativeFluid.amount);
    }

    @Test
    public void noNativeFluidArrayStillProducesConvertedStacksBeyondInt() {
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { new ItemStack(new Item(), Integer.MAX_VALUE) },
            1,
            i -> 10_000,
            null,
            2,
            i -> 10_000,
            1,
            stack -> fluid(2));
        assertEquals(0, outputs.items(1).length);
        FluidStack[] fluids = outputs.fluids(1);
        assertEquals(2, fluids.length);
        assertEquals(Integer.MAX_VALUE, fluids[0].amount);
        assertEquals(Integer.MAX_VALUE, fluids[1].amount);
    }

    @Test
    public void guaranteedMultiplesDoNotOverflowAtMaximumParallel() {
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { new ItemStack(new Item()) },
            1,
            i -> 10_000,
            null,
            0,
            i -> 10_000,
            2,
            null);
        assertEquals(Integer.MAX_VALUE, outputs.limitParallel(Integer.MAX_VALUE));
        ItemStack[] items = outputs.items(Integer.MAX_VALUE);
        assertEquals(2, items.length);
        assertEquals(Integer.MAX_VALUE, items[0].stackSize);
        assertEquals(Integer.MAX_VALUE, items[1].stackSize);
    }

    @Test
    public void worstCaseIncludesBothFluidChanceAndConversionBeforeParallelIsChosen() {
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { new ItemStack(new Item(), Integer.MAX_VALUE) },
            1,
            i -> 1,
            new FluidStack[] { fluid(Integer.MAX_VALUE) },
            2,
            i -> 10_000,
            1.5,
            stack -> fluid(2));
        // Two converted int stacks plus two from the native slot, counting fractional chances at their maximum.
        assertEquals(16_384, outputs.limitParallel(Integer.MAX_VALUE));
        assertEquals(
            4,
            outputs.maximumFluids()
                .size());
        assertEquals(
            0,
            outputs.maximumItems()
                .size());
    }

    @Test
    public void protectionCountsLargeStacksAndOnlyTheFluidsThatCanBeProduced() {
        ItemStack metal = new ItemStack(new Item(), 2);
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { metal, new ItemStack(new Item(), 80) },
            2,
            i -> i == 0 ? 1 : 10_000,
            new FluidStack[] { fluid(10) },
            1,
            i -> 10_000,
            2,
            stack -> stack == metal ? fluid(144) : null);
        assertEquals(
            160,
            outputs.maximumItems()
                .get(0).stackSize);
        assertEquals(
            1,
            outputs.maximumFluids()
                .size());
        assertEquals(
            288,
            outputs.maximumFluids()
                .get(0).amount);
    }

    @Test
    public void refusesImpossibleSingleOutputsBeforeMultiplyingByChance() {
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { new ItemStack(new Item(), Integer.MAX_VALUE) },
            1,
            i -> Integer.MAX_VALUE,
            null,
            1,
            i -> 0,
            1,
            stack -> fluid(Integer.MAX_VALUE));
        assertEquals(0, outputs.limitParallel(1));
    }

    @Test
    public void emptyAndZeroChanceSlotsDoNotRequireOutputSpace() {
        MTParallelOutputs outputs = new MTParallelOutputs(
            new ItemStack[] { null, new ItemStack(new Item(), 0), new ItemStack(new Item()) },
            3,
            i -> i == 2 ? 0 : 10_000,
            new FluidStack[] { null, fluid(0), fluid(10) },
            3,
            i -> i == 2 ? 0 : 10_000,
            1,
            null);
        assertEquals(0, outputs.items(1).length);
        assertEquals(0, outputs.fluids(1).length);
        assertEquals(
            7,
            outputs.protect(null, true, true, 7)
                .getMaxParallel());
    }

    // FluidRegistry requires an active FML loader. These tests only need the amount and a copy operation.
    private static final Gson EMPTY_STACK = new GsonBuilder().excludeFieldsWithoutExposeAnnotation()
        .create();

    private static FluidStack fluid(int amount) {
        FluidStack stack = EMPTY_STACK.fromJson("{}", TestFluidStack.class);
        stack.amount = amount;
        return stack;
    }

    private static final class TestFluidStack extends FluidStack {

        private TestFluidStack(FluidStack original) {
            super(original, 1);
        }

        @Override
        public FluidStack copy() {
            return MTParallelOutputsTest.fluid(amount);
        }
    }
}
