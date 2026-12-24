package com.refinedmods.refinedstorage.legacy.grid;

import java.util.ArrayList;
import java.util.List;

import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewItem;
import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreviewNode;

/** Parent numbers are one-based and remain meaningful when a dependency crosses a page boundary. */
record GridPreviewRow(PreviewItem item, int depth, int parent) {

    static List<GridPreviewRow> tree(TreePreviewNode root) {
        List<GridPreviewRow> rows = new ArrayList<>();
        if (root != null) append(rows, root, 0, 0);
        return rows;
    }

    private static void append(List<GridPreviewRow> rows, TreePreviewNode node, int depth, int parent) {
        PreviewItem item = new PreviewItem(
            node.getResource(),
            node.getAvailable(),
            node.getMissing(),
            node.getToCraft());
        rows.add(new GridPreviewRow(item, depth, parent));
        int index = rows.size();
        for (TreePreviewNode child : node.getChildren()) append(rows, child, depth + 1, index);
    }
}
