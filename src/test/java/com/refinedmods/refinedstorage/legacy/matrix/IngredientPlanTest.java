package com.refinedmods.refinedstorage.legacy.matrix;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;

public class IngredientPlanTest {

    private final RSKey a = RSKeyTest.sampleItem("example:a");
    private final RSKey b = RSKeyTest.sampleItem("example:b");
    private final RSKey c = RSKeyTest.sampleItem("example:c");

    @Test
    public void relocatesEarlierChoiceAndPreservesEmptySlots() {
        List<List<RSKey>> slots = List.of(List.of(a, b), List.of(), List.of(c, a), List.of(a, c));
        IngredientPlan plan = IngredientPlan.choose(slots, k -> 1, false);
        assertEquals(1, plan.amount());
        assertArrayEquals(new RSKey[] { b, null, c, a }, plan.keys());
    }

    @Test
    public void maximumRespectsPerSlotLimitsAndStockSharedBetweenRepeatedInputs() {
        RSKey tool = RSKeyTest.sampleItem("example:tool", new ItemStack(new Item().setMaxStackSize(1)));
        List<List<RSKey>> slots = List.of(List.of(tool, a), List.of(a), List.of(b, c));
        Map<RSKey, Integer> stock = Map.of(a, 29, b, 13, c, 15, tool, 900);
        IngredientPlan plan = IngredientPlan.choose(slots, stock::get, true);
        assertEquals(14, plan.amount());
        assertArrayEquals(new RSKey[] { a, a, c }, plan.keys());
        assertEquals(
            1,
            IngredientPlan.choose(slots, stock::get, false)
                .amount());
        assertEquals(
            64,
            IngredientPlan.choose(List.of(List.of(a)), k -> Integer.MAX_VALUE, true)
                .amount());
    }

    @Test
    public void requestedBatchCountCapsTheServerAssignment() {
        List<List<RSKey>> slots = List.of(List.of(a), List.of(a), List.of(b));
        assertEquals(
            7,
            IngredientPlan.choose(slots, k -> 49, 7, false)
                .amount());
        assertEquals(
            24,
            IngredientPlan.choose(slots, k -> 49, 25, false)
                .amount());
        assertEquals(
            64,
            IngredientPlan.choose(slots, k -> 1024, Integer.MAX_VALUE, false)
                .amount());
        assertEquals(
            1,
            IngredientPlan.choose(slots, k -> 49, -10, false)
                .amount());
    }

    @Test
    public void shufflesOccupiedCellsAndSharesSurplusWithoutMutatingLiveStacks() {
        ItemStack original = a.item(9);
        ItemStack[] matrix = { b.item(4), c.item(4), original, null };
        new IngredientPlan(new RSKey[] { a, b, c, a }, 4).arrange(matrix);
        assertTrue(a.sameItem(matrix[0]));
        assertTrue(b.sameItem(matrix[1]));
        assertTrue(c.sameItem(matrix[2]));
        assertTrue(a.sameItem(matrix[3]));
        assertEquals(5, matrix[0].stackSize);
        assertEquals(4, matrix[3].stackSize);
        assertEquals(9, original.stackSize);
    }

    @Test
    public void rearrangingNeverLosesDisplacedStacksOrStealsRequiredInputs() {
        Random random = new Random(1980);
        RSKey[] options = { a, b, c, null };
        for (int attempt = 0; attempt < 400; attempt++) {
            RSKey[] wanted = new RSKey[9];
            ItemStack[] matrix = new ItemStack[9];
            int amount = random.nextInt(64) + 1;
            int[] protectedUnits = new int[9];
            int[] balance = new int[3];
            for (int i = 0; i < 9; i++) {
                wanted[i] = options[random.nextInt(options.length)];
                int item = random.nextInt(options.length);
                if (options[item] == null) continue;
                matrix[i] = options[item].item(random.nextInt(64) + 1);
                balance[item] += matrix[i].stackSize;
                if (wanted[i] == options[item]) protectedUnits[i] = Math.min(amount, matrix[i].stackSize);
            }
            new IngredientPlan(wanted, amount).arrange(matrix);
            for (int i = 0; i < matrix.length; i++) {
                ItemStack stack = matrix[i];
                if (protectedUnits[i] > 0) {
                    assertTrue(wanted[i].sameItem(stack));
                    assertTrue(stack.stackSize >= protectedUnits[i]);
                }
                if (stack == null) continue;
                assertTrue(stack.stackSize > 0 && stack.stackSize <= 64);
                for (int j = 0; j < balance.length; j++) {
                    if (options[j].sameItem(stack)) balance[j] -= stack.stackSize;
                }
            }
            assertArrayEquals(new int[3], balance);
        }
    }

    @Test
    public void incompleteRecipesRetainRequestedKeysForGhostTemplates() {
        IngredientPlan plan = IngredientPlan.choose(List.of(List.of(a), List.of(b, c)), k -> 0, true);
        assertEquals(1, plan.amount());
        assertArrayEquals(new RSKey[] { a, b }, plan.keys());
        assertNull(IngredientPlan.choose(List.of(List.of(), List.of()), k -> 64, true));
    }

    @Test
    public void presenceHintsReserveScarceMaterialsForConstrainedSlots() {
        List<List<RSKey>> slots = List.of(List.of(a, b), List.of(a), List.of(), List.of(a, c));
        RSKey[] preview = GridMatrix.previewIngredients(slots, k -> k.equals(b) ? 0 : 1);
        assertArrayEquals(new RSKey[] { null, a, null, c }, preview);
        assertArrayEquals(new RSKey[2], GridMatrix.previewIngredients(List.of(List.of(), List.of()), k -> 10));
    }

    @Test
    public void overlappingAlternativesFindTheSameMaximumAsExhaustiveAssignment() {
        Random random = new Random(8181);
        List<RSKey> keys = List.of(a, b, c);
        for (int attempt = 0; attempt < 160; attempt++) {
            List<List<RSKey>> slots = new ArrayList<>();
            for (int slot = 0; slot < 6; slot++) {
                List<RSKey> options = new ArrayList<>();
                for (RSKey key : keys) {
                    if (random.nextBoolean()) options.add(key);
                }
                if (options.isEmpty()) options.add(keys.get(random.nextInt(3)));
                slots.add(options);
            }
            int[] stock = { 1 + random.nextInt(120), 1 + random.nextInt(120), 1 + random.nextInt(120) };
            int maximum = best(slots, keys, stock, new int[3], 0);
            IngredientPlan plan = IngredientPlan.choose(slots, k -> stock[keys.indexOf(k)], true);
            assertEquals(Math.max(1, maximum), plan.amount());
            if (maximum == 0) continue;
            for (int i = 0; i < slots.size(); i++) {
                RSKey key = plan.keys()[i];
                assertTrue(
                    slots.get(i)
                        .contains(key));
                stock[keys.indexOf(key)] -= plan.amount();
            }
            for (int remaining : stock) assertTrue(remaining >= 0);
        }
    }

    private static int best(List<List<RSKey>> slots, List<RSKey> keys, int[] stock, int[] uses, int position) {
        if (position == slots.size()) {
            int amount = 64;
            for (int i = 0; i < stock.length; i++) {
                if (uses[i] > 0) amount = Math.min(amount, stock[i] / uses[i]);
            }
            return amount;
        }
        int max = 0;
        for (RSKey candidate : slots.get(position)) {
            int index = keys.indexOf(candidate);
            uses[index]++;
            max = Math.max(max, best(slots, keys, stock, uses, position + 1));
            uses[index]--;
        }
        return max;
    }
}
