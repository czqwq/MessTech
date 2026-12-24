package com.refinedmods.refinedstorage.legacy.integration.nei;

import static org.junit.Assert.*;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;

public class CraftingIngredientsTest {

    private final RSKey a = RSKeyTest.sampleItem("example:a");
    private final RSKey b = RSKeyTest.sampleItem("example:b");
    private final RSKey c = RSKeyTest.sampleItem("example:c");

    @Test
    public void countsOnlyMissingOccurrencesIncludingOverlappingAlternatives() {
        List<List<RSKey>> cells = List.of(List.of(a, b), List.of(a), List.of(), List.of(c), List.of(b));
        CraftingIngredients result = CraftingIngredients.preview(cells, key -> key.equals(a) ? 1 : 0, b::equals);
        assertTrue(result.present(1));
        assertNull(result.request(1));
        assertFalse(result.present(0));
        assertArrayEquals(new RSKey[] { b, null, null, null, b }, result.missing());
    }

    @Test
    public void fullStockAndEmptySlotsNeverRequestAutocrafting() {
        List<List<RSKey>> cells = List.of(List.of(a, b), List.of(b), List.of(), List.of(a));
        CraftingIngredients result = CraftingIngredients.preview(cells, key -> Long.MAX_VALUE, key -> true);
        assertTrue(result.present(0));
        assertTrue(result.present(1));
        assertFalse(result.present(2));
        assertTrue(result.present(3));
        assertArrayEquals(new RSKey[4], result.missing());
    }

    @Test
    public void preservesStockAndPatternsInLargeOreDictionary() {
        Set<RSKey> variants = new LinkedHashSet<>();
        for (int i = 0; i < 80; i++) variants.add(RSKeyTest.sampleItem("example:variant_" + i));
        variants.add(b);
        variants.add(c);
        variants.add(a);
        List<RSKey> ranked = CraftingIngredients.rank(variants, key -> key.equals(a) ? 1 : 0, Set.of(b, c)::contains);
        assertEquals(64, ranked.size());
        assertEquals(List.of(a, b, c), ranked.subList(0, 3));
    }
}
