package com.refinedmods.refinedstorage.legacy.grid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreviewNode;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;

public class GridPreviewRowTest {

    private record Key(String name) implements ResourceKey {}

    private static TreePreviewNode node(String name, TreePreviewNode... children) {
        return new TreePreviewNode(new Key(name), 7, 4, 2, 1, List.of(children));
    }

    @Test
    public void preservesParentsAndAmountsAcrossPageBoundaries() {
        List<GridPreviewRow> rows = GridPreviewRow.tree(node("A", node("B", node("C"), node("D")), node("E")));
        assertEquals(5, rows.size());
        assertEquals(
            0,
            rows.get(0)
                .parent());
        assertEquals(
            2,
            rows.get(3)
                .parent());
        assertEquals(
            2,
            rows.get(3)
                .depth());
        assertEquals(
            1,
            rows.get(4)
                .parent());
        assertEquals(
            new Key("E"),
            rows.get(4)
                .item()
                .resource());
        assertEquals(
            4,
            rows.get(4)
                .item()
                .toCraft());
        assertEquals(
            2,
            rows.get(4)
                .item()
                .available());
        assertEquals(
            1,
            rows.get(4)
                .item()
                .missing());
        assertTrue(
            GridPreviewRow.tree(null)
                .isEmpty());
    }
}
