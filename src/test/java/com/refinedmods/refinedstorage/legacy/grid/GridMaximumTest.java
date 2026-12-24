package com.refinedmods.refinedstorage.legacy.grid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GridMaximumTest {

    @Test
    public void findsExactUpperBoundaryWithoutOverflowOrZeroProbes() {
        for (int stock : new int[] { 0, 1, 2, 3, 64, 77, 1000, 45000, 1 << 30, Integer.MAX_VALUE - 1,
            Integer.MAX_VALUE }) {
            GridMaximum search = new GridMaximum();
            int probes = 0;
            do {
                assertTrue(search.candidate() > 0);
                assertTrue(++probes <= 62);
            } while (!search.advance(search.candidate() <= stock));
            assertEquals(stock, search.available());
        }
    }
}
