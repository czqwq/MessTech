package com.refinedmods.refinedstorage.legacy.grid;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GridTasksTest {

    @Test
    public void repeatedOutputsAreWeightedByRequestedAmount() {
        GridTasks.Progress progress = new GridTasks.Progress();
        progress.add(3, 0.5);
        progress.add(1, 1);
        assertEquals(62, progress.percent());
    }

    @Test
    public void malformedProgressDoesNotCorruptOtherRequests() {
        GridTasks.Progress progress = new GridTasks.Progress();
        progress.add(0, 1);
        progress.add(2, Double.NaN);
        progress.add(2, Double.POSITIVE_INFINITY);
        assertEquals(0, progress.percent());
        progress.add(Long.MAX_VALUE, 2);
        progress.add(Long.MAX_VALUE, -1);
        assertEquals(50, progress.percent());
    }
}
