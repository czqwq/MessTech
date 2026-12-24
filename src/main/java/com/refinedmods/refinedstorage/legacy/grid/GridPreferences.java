package com.refinedmods.refinedstorage.legacy.grid;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Per-client grid preferences. Pinned resources are local display templates, never requested inventory. */
@SideOnly(Side.CLIENT)
final class GridPreferences {

    static final int REDSTONE = 0;
    static final int VIEW = 1;
    static final int TYPE = 2;
    static final int DIRECTION = 3;
    static final int SORT = 4;
    static final int FOCUS = 5;
    static final int SYNC = 6;
    static final int SIZE = 7;

    private static final String[] NAMES = { "redstone", "view", "type", "direction", "sort", "focus", "sync", "size" };
    private static final int[] MODES = { 3, 3, 3, 2, 4, 2, 3, 4 };
    private static GridPreferences instance;

    final List<RSKey> pins = new ArrayList<>();
    final List<String> history = new ArrayList<>();
    String lastSearch = "";
    private final int[] settings = new int[NAMES.length];
    private final Path file;
    private boolean dirty;
    private boolean notifyOnCompletion = true;
    private boolean treePreview;

    static GridPreferences get() {
        if (instance == null) instance = new GridPreferences();
        return instance;
    }

    private GridPreferences() {
        file = Minecraft.getMinecraft().mcDataDir.toPath()
            .resolve("config")
            .resolve("refinedstorage-grid.dat");
        if (!Files.isRegularFile(file)) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            NBTTagCompound data = CompressedStreamTools.func_152456_a(input, new NBTSizeTracker(1024 * 1024));
            if (data.hasKey("notify")) notifyOnCompletion = data.getBoolean("notify");
            treePreview = data.getBoolean("treePreview");
            for (int i = 1; i < settings.length; i++) {
                settings[i] = Math.floorMod(data.getInteger(NAMES[i]), MODES[i]);
            }
            NBTTagList saved = data.getTagList("pins", NBT.TAG_COMPOUND);
            for (int i = 0; i < Math.min(saved.tagCount(), GridContainer.COLUMNS); i++) {
                RSKey key = RSKey.read(saved.getCompoundTagAt(i));
                if (key != null && !pins.contains(key)) pins.add(key);
            }
        } catch (IOException | RuntimeException e) {
            RefinedStorage.LOG.warn("Could not read grid preferences from {}", file, e);
        }
    }

    int get(int option) {
        return settings[option];
    }

    boolean notifyOnCompletion() {
        return notifyOnCompletion;
    }

    void toggleNotification() {
        notifyOnCompletion = !notifyOnCompletion;
        dirty = true;
    }

    boolean treePreview() {
        return treePreview;
    }

    void toggleTreePreview() {
        treePreview = !treePreview;
        dirty = true;
    }

    String key(int option, int value) {
        return NAMES[option] + "." + value;
    }

    void cycle(int option, int step) {
        settings[option] = Math.floorMod(settings[option] + step, MODES[option]);
        dirty = true;
    }

    int rows(int available) {
        int wanted = switch (get(SIZE)) {
            case 1 -> 3;
            case 2 -> 6;
            case 3 -> 12;
            default -> available;
        };
        return Math.max(1, Math.min(available, wanted));
    }

    boolean togglePin(RSKey key) {
        if (!pins.remove(key)) {
            if (pins.size() >= GridContainer.COLUMNS || RSContainer.encodedSize(key.write()) > 32 * 1024) return false;
            pins.add(key);
        }
        dirty = true;
        return true;
    }

    void remember(String query) {
        if (query.trim()
            .isEmpty()) return;
        history.remove(query);
        history.add(0, query);
        if (history.size() > 32) history.remove(history.size() - 1);
    }

    void save() {
        if (!dirty) return;
        NBTTagCompound data = new NBTTagCompound();
        data.setBoolean("notify", notifyOnCompletion);
        data.setBoolean("treePreview", treePreview);
        for (int i = 1; i < settings.length; i++) data.setInteger(NAMES[i], settings[i]);
        NBTTagList saved = new NBTTagList();
        for (RSKey key : pins) saved.appendTag(key.write());
        data.setTag("pins", saved);
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(temp))) {
                CompressedStreamTools.write(data, output);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            RefinedStorage.LOG.warn("Could not save grid preferences to {}", file, e);
        }
    }
}
