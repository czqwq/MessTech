package com.refinedmods.refinedstorage.legacy.relay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import org.junit.Test;

public class RelayGraphTest {

    @Test
    public void isolateCyclesWithoutDroppingIndependentBranches() {
        RelayGraph<Integer> graph = new RelayGraph<>();
        graph.connect(0, 1);
        graph.connect(1, 2);
        graph.connect(2, 3);
        graph.connect(3, 1);
        graph.connect(2, 4);
        graph.connect(1, 4);
        graph.connect(4, 5);
        graph.connect(5, 4);
        graph.connect(5, 6);
        graph.connect(6, 6);
        List<Integer> nodes = Arrays.asList(7, 4, 3, 2, 5, 6, 0, 1);
        List<Integer> order = graph.sort(nodes);
        assertEquals(nodes.size(), order.size());
        assertEquals(new HashSet<>(nodes), new HashSet<>(order));
        assertTrue(graph.cyclic(1, 2));
        assertTrue(graph.cyclic(2, 3));
        assertTrue(graph.cyclic(3, 1));
        assertTrue(graph.cyclic(4, 5));
        assertTrue(graph.cyclic(5, 4));
        assertTrue(graph.cyclic(6, 6));
        assertFalse(graph.cyclic(0, 1));
        assertFalse(graph.cyclic(1, 4));
        assertFalse(graph.cyclic(2, 4));
        assertFalse(graph.cyclic(5, 6));
        assertTrue(order.indexOf(0) < order.indexOf(1));
        assertTrue(order.indexOf(1) < order.indexOf(4));
        assertTrue(order.indexOf(2) < order.indexOf(4));
        assertTrue(order.indexOf(5) < order.indexOf(6));
    }

    @Test
    public void parallelPathsAreNotCycles() {
        RelayGraph<Integer> graph = new RelayGraph<>();
        graph.connect(0, 1);
        graph.connect(0, 1);
        graph.connect(0, 2);
        graph.connect(1, 3);
        graph.connect(2, 3);
        List<Integer> order = graph.sort(Arrays.asList(3, 2, 1, 0));
        assertEquals(4, order.size());
        assertEquals(Integer.valueOf(0), order.get(0));
        assertEquals(Integer.valueOf(3), order.get(3));
        assertFalse(graph.cyclic(0, 1));
        assertFalse(graph.cyclic(1, 3));
        assertFalse(graph.cyclic(2, 3));
    }

    @Test
    public void paymentIncludesStorageOnlyInputsAndKeepsEnergyOrderInMixedCycles() {
        RelayGraph<Integer> graph = new RelayGraph<>();
        graph.connect(0, 1);
        graph.connect(1, 2);
        graph.connect(2, 3);
        List<Integer> sourceFirst = Arrays.asList(0, 1, 2, 3);
        assertEquals(sourceFirst, graph.paymentOrder(Arrays.asList(3, 2, 1, 0)));
        // 1 powers 2, and 2 passes storage back to 1. Energy ordering must still take precedence.
        graph.connect(2, 1);
        assertEquals(sourceFirst, graph.paymentOrder(Arrays.asList(3, 1, 2, 0)));
    }

    @Test
    public void orderingDoesNotDependOnJavaRecursionDepth() {
        RelayGraph<Integer> graph = new RelayGraph<>();
        List<Integer> nodes = new ArrayList<>();
        for (int i = 9999; i >= 0; i--) {
            nodes.add(i);
            if (i > 0) graph.connect(i - 1, i);
        }
        List<Integer> order = graph.sort(nodes);
        for (int i = 0; i < nodes.size(); i++) assertEquals(Integer.valueOf(i), order.get(i));
    }
}
