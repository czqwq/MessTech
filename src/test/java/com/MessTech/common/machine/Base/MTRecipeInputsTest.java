package com.MessTech.common.machine.Base;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.MessTech.common.machine.Base.MTRecipeInputs.Inventory;
import com.MessTech.common.machine.Base.MTRecipeInputs.Option;
import com.MessTech.common.machine.Base.MTRecipeInputs.Plan;

import gregtech.api.util.GTUtility.ItemId;

/** Exercise the shared item/fluid allocator without bootstrapping Forge's fluid registry. */
public class MTRecipeInputsTest {

    private final Item sample = new Item();

    private Inventory inventory(int... sizes) {
        return new Inventory(
            Arrays.stream(sizes)
                .mapToObj(n -> new ItemStack(sample, n))
                .toArray(ItemStack[]::new),
            null);
    }

    @Test
    public void platinumBatchExceedsIntInAggregateEvenWhenEachHatchFits() {
        int[] unit = { 138000, 259500, 186000, 41400, 3333 };
        Inventory inputs = inventory(
            Arrays.stream(unit)
                .map(n -> n * 6000)
                .toArray());
        for (int i = 0; i < unit.length; i++) inputs.add(10000, new Option(unit[i], i));
        assertEquals(
            3769398000L,
            Arrays.stream(inputs.stock)
                .asLongStream()
                .sum());
        assertEquals(6000, inputs.maxParallel(Integer.MAX_VALUE));
        assertNull(inputs.plan(6001, true));
        Plan plan = inputs.plan(6000, true);
        assertTrue(plan.commit());
        for (ItemStack stack : inputs.items) assertEquals(0, stack.stackSize);
    }

    @Test
    public void oneIngredientCanSpanIntSizedStacksWithoutOverflow() {
        Inventory inputs = inventory(Integer.MAX_VALUE, Integer.MAX_VALUE);
        inputs.add(10000, new Option(2, 0, 1));
        assertEquals(Integer.MAX_VALUE, inputs.maxParallel(Integer.MAX_VALUE));
        Plan plan = inputs.plan(Integer.MAX_VALUE, true);
        assertTrue(plan.commit());
        assertEquals(0, inputs.items[0].stackSize);
        assertEquals(0, inputs.items[1].stackSize);

        Inventory impossible = inventory(Integer.MAX_VALUE);
        impossible.add(10000, new Option(Long.MAX_VALUE, 0));
        assertEquals(0, impossible.maxParallel(Integer.MAX_VALUE));
        assertNull(impossible.plan(Integer.MAX_VALUE, true));
    }

    @Test
    public void aLockedIngredientKeepsItsOwnIdentityAndLongBudgetAcrossStacks() {
        Inventory inputs = inventory(100, Integer.MAX_VALUE, Integer.MAX_VALUE);
        ItemId other = ItemId.create(new Item(), 0, null);
        ItemId locked = ItemId.create(sample, 0, null);
        inputs.restrict(0, other, null);
        inputs.restrict(1, locked, 2);
        inputs.restrict(2, locked, 2);
        inputs.add(10000, new Option(2, inputs.slots(0, 3, i -> true)));
        assertEquals(Integer.MAX_VALUE, inputs.maxParallel(Integer.MAX_VALUE));
        assertTrue(
            inputs.plan(Integer.MAX_VALUE, true)
                .commit());
        assertEquals(100, inputs.items[0].stackSize);
        assertEquals(0, inputs.items[1].stackSize);
        assertEquals(0, inputs.items[2].stackSize);
    }

    @Test
    public void repeatedReferencesAndOverlappingSlotsCannotFundTwoDebits() {
        ItemStack stack = new ItemStack(sample, 9);
        Inventory inputs = new Inventory(new ItemStack[] { null, stack, stack }, null);
        int[] slots = inputs.slots(0, 3, i -> true);
        inputs.add(10000, new Option(3, slots));
        inputs.add(10000, new Option(1, slots));
        assertEquals(2, inputs.maxParallel(10));
        assertNull(inputs.plan(3, true));
        assertEquals(9, stack.stackSize);
        assertTrue(
            inputs.plan(2, true)
                .commit());
        assertEquals(1, stack.stackSize);
    }

    @Test
    public void alternativesUseTheirOwnAmountAndRespectExactSlots() {
        Inventory inputs = inventory(100, 54);
        inputs.add(10000, new Option(2, 0), new Option(3, 1));
        inputs.add(10000, new Option(5, 0));
        assertEquals(18, inputs.maxParallel(100));
        assertTrue(
            inputs.plan(18, true)
                .commit());
        assertEquals(10, inputs.items[0].stackSize);
        assertEquals(0, inputs.items[1].stackSize);
    }

    @Test
    public void catalystMustExistAndChanceInputsMustBePresentEvenOnZeroConsumption() {
        Inventory missing = inventory(10);
        missing.add(10000, new Option(0));
        assertEquals(0, missing.maxParallel(1));
        assertNull(missing.plan(1, true));
        Inventory inputs = inventory(0, 6, 10);
        inputs.add(10000, new Option(0, 0));
        inputs.add(0, new Option(2, 1));
        inputs.add(10000, new Option(1, 2));
        assertEquals(3, inputs.maxParallel(10));
        assertTrue(
            inputs.plan(3, true)
                .commit());
        assertEquals(0, inputs.items[0].stackSize);
        assertEquals(6, inputs.items[1].stackSize);
        assertEquals(7, inputs.items[2].stackSize);
    }

    @Test
    public void commitChecksEveryReservedInputBeforeChangingAnyOfThem() {
        Inventory inputs = inventory(10, 4);
        inputs.add(10000, new Option(5, 0));
        inputs.add(10000, new Option(2, 1));
        Plan plan = inputs.plan(2, true);
        assertNotNull(plan);
        assertTrue(plan.valid());
        assertEquals(10, inputs.items[0].stackSize);
        ItemStack original = inputs.items[1];
        inputs.items[1] = original.copy();
        assertFalse(plan.commit());
        inputs.items[1] = original;
        original.stackSize--;
        assertFalse(plan.commit());
        original.stackSize++;
        original.setTagCompound(new NBTTagCompound());
        assertFalse(plan.commit());
        assertEquals(10, inputs.items[0].stackSize);
        original.setTagCompound(null);
        assertTrue(plan.commit());
        assertFalse(plan.valid());
        assertFalse(plan.commit());
        assertEquals(0, inputs.items[0].stackSize);
        assertEquals(0, original.stackSize);
    }
}
