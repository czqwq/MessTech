package com.refinedmods.refinedstorage.legacy.grid;

import static com.refinedmods.refinedstorage.legacy.grid.GridPreferences.DIRECTION;
import static com.refinedmods.refinedstorage.legacy.grid.GridPreferences.SORT;
import static com.refinedmods.refinedstorage.legacy.grid.GridPreferences.TYPE;
import static com.refinedmods.refinedstorage.legacy.grid.GridPreferences.VIEW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.oredict.OreDictionary;

import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Localized query state. A stock update only reindexes the affected keys, including quantity predicates. */
@SideOnly(Side.CLIENT)
final class GridView {

    private final GridCatalog catalog;
    private final GridPreferences prefs;
    private final Map<RSKey, Row> rows = new HashMap<>();
    private TreeSet<Row> matches;
    private final List<Row> visible = new ArrayList<>();
    private Iterator<Row> nextVisible;
    private List<Row> frozen;
    private List<RSKey> matrix;
    private String query = "";
    private Predicate<GridQuery.Row> filter = row -> true;
    private boolean invalid;

    GridView(GridCatalog catalog, GridPreferences prefs) {
        this.catalog = catalog;
        this.prefs = prefs;
        rebuild();
    }

    private Comparator<Row> comparator() {
        Comparator<Row> primary = switch (prefs.get(SORT)) {
            case 1 -> Comparator.comparing(Row::names);
            case 2 -> Comparator.comparingInt(Row::id);
            case 3 -> Comparator.comparingLong(row -> row.entry.time());
            default -> Comparator.comparingLong(Row::amount);
        };
        if (prefs.get(DIRECTION) == 0) primary = primary.reversed();
        return primary.thenComparing(Row::names)
            .thenComparing(row -> row.key.registryName())
            .thenComparingInt(row -> row.entry.id());
    }

    void rebuild() {
        matches = new TreeSet<>(comparator());
        visible.clear();
        nextVisible = null;
        frozen = null;
        catalog.changed.addAll(catalog.entries.keySet());
    }

    void search(String text) {
        if (query.equals(text)) return;
        query = text;
        try {
            filter = GridQuery.parse(text);
            invalid = false;
        } catch (IllegalArgumentException ex) {
            filter = row -> false;
            invalid = true;
        }
        rebuild();
    }

    boolean invalid() {
        return invalid;
    }

    int pending() {
        return catalog.changed.size();
    }

    void update(boolean freezeOrder, Set<RSKey> ingredients) {
        if (catalog.reset) {
            rows.clear();
            rebuild();
            catalog.reset = false;
        }
        // Keep a full snapshot only when SHIFT freezes the ordering. Normal delta batches invalidate
        // the cached prefix instead of copying the complete sorted set for each frame of an initial sync.
        if (!freezeOrder) frozen = null;
        else if (frozen == null && !matches.isEmpty()) frozen = new ArrayList<>(matches);
        if (!catalog.changed.isEmpty()) {
            visible.clear();
            nextVisible = null;
        }
        // A modded tooltip can be expensive. Yield after a small budget rather than blocking a frame
        // while the first localized search on a very large disk is being populated.
        long until = System.nanoTime() + 4_000_000;
        Iterator<RSKey> dirty = catalog.changed.iterator();
        int work = 0;
        while (dirty.hasNext() && work++ < 512) {
            RSKey key = dirty.next();
            dirty.remove();
            Row row = rows.get(key);
            if (row != null) matches.remove(row);
            GridCatalog.Entry entry = catalog.entries.get(key);
            if (entry == null) {
                rows.remove(key);
            } else {
                if (row == null) {
                    row = new Row(key);
                    rows.put(key, row);
                }
                row.entry = entry;
                if (accepts(entry) && filter.test(row)) matches.add(row);
            }
            if ((work & 15) == 0 && System.nanoTime() >= until) break;
        }
        if (ingredients == null) {
            matrix = null;
        } else {
            matrix = new ArrayList<>();
            for (RSKey key : ingredients) {
                if (catalog.entries.containsKey(key)) matrix.add(key);
            }
        }
    }

    private boolean accepts(GridCatalog.Entry entry) {
        int type = prefs.get(TYPE);
        if (type == 1 && entry.key()
            .isFluid() || type == 2
                && !entry.key()
                    .isFluid())
            return false;
        int view = prefs.get(VIEW);
        return view == 0 || (view == 1) == (entry.craftable() || entry.inventoryPattern());
    }

    boolean showPins(int totalRows, boolean hasPins) {
        return matrix == null && !invalid && query.isEmpty() && hasPins && totalRows > 1;
    }

    int size() {
        if (matrix != null) return matrix.size();
        return frozen == null ? matches.size() : frozen.size();
    }

    RSKey get(int index) {
        if (index < 0 || index >= size()) return null;
        if (matrix != null) return matrix.get(index);
        if (frozen != null) return frozen.get(index).key;
        if (nextVisible == null) nextVisible = matches.iterator();
        while (visible.size() <= index) visible.add(nextVisible.next());
        return visible.get(index).key;
    }

    static String plain(String line) {
        String stripped = EnumChatFormatting.getTextWithoutFormattingCodes(line);
        return stripped == null ? "" : stripped;
    }

    static List<String> tooltip(RSKey key) {
        Minecraft client = Minecraft.getMinecraft();
        if (!key.isFluid()) {
            try {
                List<String> lines = key.item(1)
                    .getTooltip(client.thePlayer, client.gameSettings.advancedItemTooltips);
                if (lines != null && !lines.isEmpty()) return new ArrayList<>(lines);
            } catch (RuntimeException ignored) {
                // A third-party tooltip may require a currently loaded world or variant.
            }
        }
        List<String> fallback = new ArrayList<>();
        fallback.add(key.name());
        fallback.add(EnumChatFormatting.BLUE + key.modId());
        return fallback;
    }

    private static final class Row implements GridQuery.Row {

        private final RSKey key;
        private GridCatalog.Entry entry;
        private String names;
        private String mods;
        private String ores;
        private String tooltip;
        private int id = -1;

        Row(RSKey key) {
            this.key = key;
        }

        int id() {
            if (id < 0) {
                id = key.isFluid() ? FluidRegistry.getFluidID(key.registryName())
                    : Item.getIdFromItem(
                        key.item(1)
                            .getItem());
            }
            return id;
        }

        @Override
        public long amount() {
            return entry.amount();
        }

        @Override
        public String names() {
            if (names == null) names = GridQuery.normalize(plain(key.name()) + "\n" + key.registryName());
            return names;
        }

        @Override
        public String mods() {
            if (mods == null) {
                String modId = key.modId();
                ModContainer mod = Loader.instance()
                    .getIndexedModList()
                    .get(modId);
                mods = GridQuery.normalize(modId + (mod == null ? "" : "\n" + mod.getName()));
            }
            return mods;
        }

        @Override
        public String ores() {
            if (ores == null) {
                StringBuilder list = new StringBuilder();
                ItemStack stack = key.item(1);
                if (stack != null) {
                    for (int ore : OreDictionary.getOreIDs(stack)) list.append(OreDictionary.getOreName(ore))
                        .append('\n');
                }
                ores = GridQuery.normalize(list.toString());
            }
            return ores;
        }

        @Override
        public String tooltip() {
            if (tooltip == null) tooltip = GridQuery.normalize(plain(String.join("\n", GridView.tooltip(key))));
            return tooltip;
        }
    }
}
