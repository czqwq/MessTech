package com.MessTech.common.machine.omega;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class OmegaStockingHatchesTest {

    @Test
    public void aMasterAndItsMirrorsCannotCommitTheSameExtractionTwice() {
        Object master = new Object();
        Map<String, Object> owners = Map.of("dual", master, "bus", master, "hatch", master);
        assertEquals(
            OmegaStockingHatches.DUPLICATE,
            OmegaStockingHatches.inspectOwners(owners::get, List.of("dual"), List.of("bus"), List.of()));
        assertEquals(
            OmegaStockingHatches.DUPLICATE,
            OmegaStockingHatches.inspectOwners(owners::get, List.of(), List.of("bus"), List.of("hatch")));
    }

    @Test
    public void independentHatchesWithEqualSettingsNeedSeparateSettlement() {
        record Master(int grid) {}
        Map<String, Master> owners = Map.of("first", new Master(1), "second", new Master(1));
        assertEquals(
            OmegaStockingHatches.DISTINCT,
            OmegaStockingHatches.inspectOwners(owners::get, List.of("first", "second"), List.of("regular")));
        assertEquals(
            OmegaStockingHatches.DISTINCT,
            OmegaStockingHatches.inspectOwners(owners::get, List.of("regular"), List.of("second")));
        assertEquals(
            OmegaStockingHatches.NONE,
            OmegaStockingHatches.inspectOwners(owners::get, List.of("pattern"), List.of("regular")));
    }

    @Test
    public void repeatedMarksWithinOneStockingHatchExposeOnlyOneLiveDebitPerType() {
        record Mark(String id, int amount) {}
        Mark hydrogen = new Mark("hydrogen", 2_000);
        Mark large = new Mark("fuel", Integer.MAX_VALUE);
        Mark[] offered = { hydrogen, new Mark("hydrogen", 2_000), null, large, new Mark("fuel", 3) };
        Mark[] unique = OmegaStockingHatches.distinctStock(offered, Mark::id);
        assertEquals(2, unique.length);
        assertSame(hydrogen, unique[0]);
        assertSame(large, unique[1]);
        assertEquals(2_000, offered[1].amount());
    }

    @Test
    public void twoSeparateSnapshotsCannotReserveTheSameThousandLiters() {
        for (int[] order : new int[][] { { 0, 1 }, { 1, 0 } }) {
            int[] views = { 1_000, 1_000 };
            List<Integer> starts = new ArrayList<>();
            assertTrue(OmegaStockingHatches.DISTINCT.matchWorkers(order, i -> true, i -> {
                if (views[i] < 1_000) return false;
                views[i] -= 1_000;
                starts.add(i);
                return true;
            }, () -> {
                assertEquals(1, starts.size());
                Arrays.fill(views, views[starts.get(0)]);
                return true;
            }));
            assertEquals(List.of(order[0]), starts);
        }
    }

    @Test
    public void shortExtractionStopsBeforeTheNextIdleWorkerAndSkipsBusyOnes() {
        List<Integer> attempts = new ArrayList<>();
        assertFalse(OmegaStockingHatches.DISTINCT.matchWorkers(new int[] { 3, 0, 1, 2 }, i -> i != 1, i -> {
            attempts.add(i);
            return i == 0;
        }, () -> false));
        assertEquals(List.of(3, 0), attempts);
    }

    @Test
    public void regularInputsReuseOneWindowAndTheLastWorkerNeedsNoExtraWindow() {
        List<Integer> attempts = new ArrayList<>();
        assertTrue(OmegaStockingHatches.NONE.matchWorkers(new int[] { 1, 0 }, i -> true, attempts::add, () -> false));
        assertTrue(
            OmegaStockingHatches.DISTINCT.matchWorkers(new int[] { 2, 3 }, i -> i == 2, attempts::add, () -> false));
        assertEquals(List.of(1, 0, 2), attempts);
    }
}
