package com.refinedmods.refinedstorage.legacy.device;

import java.util.Arrays;
import java.util.List;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;

/**
 * Both the client and the server use this list. The network protocol accepts an index into a specific
 * device's controls, never a client-provided NBT property or a replacement configuration.
 */
enum DeviceOption {

    REDSTONE("redstone", 4, 3),
    FILTER("blacklist", 7, 2),
    FUZZY("fuzzy", 9, 2),
    ACCESS("access", 11, 3),
    VOID("void", 14, 2),
    SCHEDULE("schedule", 16, 3),
    TRANSFER("transfer", "mode", 19, 2),
    CONSTRUCT("construct", "mode", 21, 2),
    DESTROY("destroy", "mode", 23, 2),
    COMPARE("compare", "mode", -1, 6),
    HIDDEN("hidden", 25, 2),
    LOCK("lock", 27, 6),
    ISOLATE("isolated", 33, 2),
    ENERGY("passEnergy", 35, 2),
    SECURITY("passSecurity", 37, 2),
    STORAGE("passStorage", 39, 2),
    CRAFTING("passAutocrafting", 41, 2),
    NAME("name", 43, 0),
    PRIORITY("priority", 3, 0),
    PRIORITIES("priorities", 3, 0),
    INSERT("insertPriority", 3, 0),
    EXTRACT("extractPriority", 3, 0);

    private static final DeviceOption[] RELAY_FLAGS = { ENERGY, SECURITY, STORAGE, CRAFTING };
    final String label;
    final int sprite;
    final int choices;
    private final String key;

    DeviceOption(String label, int sprite, int choices) {
        this(label, label, sprite, choices);
    }

    DeviceOption(String label, String key, int sprite, int choices) {
        this.label = label;
        this.key = key;
        this.sprite = sprite;
        this.choices = choices;
    }

    static List<DeviceOption> forNode(RSNode node) {
        if (RSContent.isStorageBlock(node.id) || node.is("disk_drive") || node.is("external_storage")) {
            return Arrays.asList(REDSTONE, FILTER, FUZZY, ACCESS, PRIORITIES, VOID);
        }
        return switch (node.id) {
            case "relay" -> Arrays
                .asList(REDSTONE, ISOLATE, ENERGY, SECURITY, STORAGE, CRAFTING, FILTER, FUZZY, ACCESS, PRIORITIES);
            case "autocrafter" -> Arrays.asList(LOCK, PRIORITY, HIDDEN, NAME);
            case "disk_interface" -> Arrays.asList(REDSTONE, TRANSFER, FILTER, FUZZY);
            case "exposer" -> Arrays.asList(REDSTONE, ACCESS);
            case "exporter" -> Arrays.asList(REDSTONE, FUZZY, SCHEDULE);
            case "importer" -> Arrays.asList(REDSTONE, FILTER, FUZZY);
            case "interface", "storage_monitor" -> Arrays.asList(REDSTONE, FUZZY);
            case "constructor" -> Arrays.asList(REDSTONE, FUZZY, SCHEDULE, CONSTRUCT);
            case "destructor" -> Arrays.asList(REDSTONE, FILTER, FUZZY, DESTROY);
            case "detector" -> Arrays.asList(COMPARE, FUZZY);
            default -> Arrays.asList(REDSTONE);
        };
    }

    int value(RSNode node) {
        return switch (this) {
            case REDSTONE -> node.redstone;
            case PRIORITY, PRIORITIES, INSERT -> node.priority;
            case EXTRACT -> node.config.hasKey(key) ? node.config.getInteger(key) : node.priority;
            case NAME -> 0;
            default -> node.config.getInteger(key);
        };
    }

    boolean enabled(RSNode node) {
        if (this == VOID && value(node) == 0) return hasAllowList(node);
        if (!node.is("relay") || this == REDSTONE || this == ISOLATE) return true;
        if (!node.config.getBoolean(ISOLATE.key)) return false;
        return switch (this) {
            case ACCESS, PRIORITIES, INSERT, EXTRACT -> node.config.getBoolean(STORAGE.key);
            case FILTER, FUZZY -> canFilter(node);
            default -> true;
        };
    }

    static boolean canFilter(RSNode node) {
        return !node.is("relay") || (node.config.getBoolean(ISOLATE.key)
            && (node.config.getBoolean(STORAGE.key) || node.config.getBoolean(CRAFTING.key)));
    }

    /** A single storage priority button edits both directions unless a modifier selects one. */
    DeviceOption priorityMode(int mode) {
        if (this != PRIORITIES) return this;
        return switch (mode) {
            case 1 -> INSERT;
            case 2 -> EXTRACT;
            default -> PRIORITIES;
        };
    }

    static long adjust(long value, int step, long min, long max) {
        value = Math.max(min, Math.min(max, value));
        if (step > 0) return value > max - step ? max : value + step;
        return value < min - step ? min : value + step;
    }

    /** Never arm voiding for an empty or negative filter. Clearing the last allowed type also disarms it. */
    static boolean hasAllowList(RSNode node) {
        if (node.config.getBoolean(FILTER.key)) return false;
        for (int i = 0; i < node.filterSlots(); i++) {
            if (node.filters[i] != null) return true;
        }
        return false;
    }

    void set(RSNode node, int next) {
        switch (this) {
            case REDSTONE -> node.redstone = next;
            case INSERT -> {
                if (!node.config.hasKey(EXTRACT.key)) node.config.setInteger(EXTRACT.key, node.priority);
                node.priority = next;
            }
            case PRIORITY -> node.priority = next;
            case PRIORITIES -> {
                node.priority = next;
                node.config.removeTag(EXTRACT.key);
            }
            case FUZZY -> {
                // Ignoring tags may expand the allowlist. Require a fresh confirmation for that wider scope.
                if (next != 0 && !node.config.getBoolean(key)) node.config.removeTag(VOID.key);
                node.config.setBoolean(key, next != 0);
            }
            case FILTER -> {
                node.config.setBoolean(key, next != 0);
                if (next != 0) node.config.removeTag(VOID.key);
            }
            case ISOLATE -> {
                node.config.setBoolean(key, next != 0);
                for (DeviceOption flag : RELAY_FLAGS) node.config.removeTag(flag.key);
            }
            default -> {
                if (choices == 2 && !key.equals("mode")) node.config.setBoolean(key, next != 0);
                else node.config.setInteger(key, next);
            }
        }
    }
}
