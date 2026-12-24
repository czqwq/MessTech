package com.refinedmods.refinedstorage.legacy.monitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Every slots line keeps its own physical nine-slot inventory, even under a shared heading. */
final class CrafterLayout {

    static final int[] SIZES = { 0, 3, 5, 8, 12 };

    private CrafterLayout() {}

    static int visibleRows(int height, int size, int maxStretch) {
        int available = Math.max(3, (height - 19 - 99 - 6) / 18);
        int requested = size == 0 ? maxStretch : SIZES[size];
        return requested == 0 ? available : Math.min(available, Math.max(3, requested));
    }

    record Line<T> (T row, boolean header, int members, boolean grouped) {}

    /** Input is sorted by translated display name, descending priority and finally block position. */
    static <T> List<Line<T>> layout(List<T> rows, Function<T, String> name, Set<String> expanded) {
        List<Line<T>> lines = new ArrayList<>();
        int start = 0;
        while (start < rows.size()) {
            String title = name.apply(rows.get(start));
            int end = start + 1;
            while (end < rows.size() && title.equals(name.apply(rows.get(end)))) ++end;
            int count = end - start;
            boolean grouped = count > 1 && !expanded.contains(title);
            for (int i = start; i < end; i++) {
                T row = rows.get(i);
                if (!grouped || i == start) lines.add(new Line<>(row, true, count, grouped));
                lines.add(new Line<>(row, false, count, grouped));
            }
            start = end;
        }
        return lines;
    }
}
