package com.MessTech.common.recipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

public class OneStepStockTest {

    @Test
    public void quantumWireUsesTheResidueAndAllThreeStrands() {
        OneStepStock<String> stock = new OneStepStock<>();
        stock.credit("rack", 1, 1);
        stock.credit("residue", 4, 1);
        assertEquals(0, stock.take("rack", 1));
        long splits = OneStepStock.runsFor(stock.take("strandA", 4), 1);
        assertEquals(4, splits);
        assertEquals(0, stock.take("residue", splits));
        stock.credit("strandA", 1, splits);
        stock.credit("strandB", 2, splits);
        stock.credit("strandC", 1, splits);
        assertEquals(0, stock.take("strandA", 4));
        assertEquals(0, stock.take("strandB", 8));
        assertEquals(0, stock.take("strandC", 4));
        assertEquals(1, stock.take("strandB", 1));
        assertEquals(1, stock.take("residue", 1));
    }

    @Test
    public void roundsBatchesOnceAndDoesNotShareStockBetweenRecipes() {
        OneStepStock<String> stock = new OneStepStock<>();
        stock.credit("chip", 4, OneStepStock.runsFor(5, 4));
        assertEquals(0, stock.take("chip", 5));
        assertEquals(2, new OneStepStock<String>().take("chip", 2));
        assertEquals(0, stock.take("chip", 2));
        assertEquals(3, stock.take("chip", 4));
    }

    @Test
    public void largeCountsDoNotWrap() {
        assertEquals(1L << 62, OneStepStock.runsFor(Long.MAX_VALUE, 2));
        assertEquals(2, OneStepStock.runsFor(2L * Integer.MAX_VALUE, Integer.MAX_VALUE));
        OneStepStock<String> stock = new OneStepStock<>();
        assertThrows(ArithmeticException.class, () -> stock.credit("chip", 2, Long.MAX_VALUE));
        stock.credit("chip", 1, Long.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> stock.credit("chip", 1, 1));
        assertEquals(0, stock.take("chip", Long.MAX_VALUE));
    }
}
