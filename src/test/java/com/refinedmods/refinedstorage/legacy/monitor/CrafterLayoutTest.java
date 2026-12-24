package com.refinedmods.refinedstorage.legacy.monitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class CrafterLayoutTest {

    private record Machine(String name, int priority) {}

    @Test
    public void equalNamesShareAHeaderButNeverShareTransferTargets() {
        Machine top = new Machine("Assembler", 9);
        Machine other = new Machine("Assembler", 3);
        Machine press = new Machine("Press", 0);
        List<Machine> machines = List.of(top, other, press);
        var grouped = CrafterLayout.layout(machines, Machine::name, Collections.emptySet());
        assertEquals(5, grouped.size());
        assertTrue(
            grouped.get(0)
                .grouped());
        assertEquals(
            2,
            grouped.get(0)
                .members());
        assertSame(
            top,
            grouped.get(1)
                .row());
        assertSame(
            other,
            grouped.get(2)
                .row());
        assertFalse(
            grouped.get(2)
                .header());
        assertTrue(
            grouped.get(3)
                .header());
        assertSame(
            press,
            grouped.get(4)
                .row());
        var expanded = CrafterLayout.layout(machines, Machine::name, Collections.singleton("Assembler"));
        assertEquals(6, expanded.size());
        assertTrue(
            expanded.get(2)
                .header());
        assertFalse(
            expanded.get(2)
                .grouped());
        assertSame(
            other,
            expanded.get(2)
                .row());
        assertSame(
            other,
            expanded.get(3)
                .row());
    }

    @Test
    public void sizeUsesScreenRoomAndAppliesStretchLimitOnlyToStretch() {
        assertEquals(6, CrafterLayout.visibleRows(240, 0, 0));
        assertEquals(4, CrafterLayout.visibleRows(240, 0, 4));
        assertEquals(6, CrafterLayout.visibleRows(240, 4, 4));
        assertEquals(3, CrafterLayout.visibleRows(360, 1, 0));
        assertEquals(5, CrafterLayout.visibleRows(360, 2, 0));
        assertEquals(8, CrafterLayout.visibleRows(360, 3, 0));
        assertEquals(12, CrafterLayout.visibleRows(360, 4, 0));
    }
}
