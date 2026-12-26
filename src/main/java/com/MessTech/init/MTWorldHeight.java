package com.MessTech.init;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.SaveHandler;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import io.github.extendedheight.api.ExtendedHeight;
import io.github.extendedheight.api.HeightRange;
import io.github.extendedheight.api.IExtendedHeightProvider;
import io.github.extendedheight.core.CubicRegistry;
import io.github.extendedheight.core.ICubicTableHolder;
import io.github.extendedheight.core.IHeightTableHolder;
import io.github.extendedheight.core.RangeRegistry;
import io.github.extendedheight.core.RangeResolver;

/** Optional Extended Height integration. Only the server chooses a range, including on integrated servers. */
public final class MTWorldHeight {

    private static final int HEIGHT = 1024;

    public static void request(World world) {
        int dimension = world.provider.dimensionId;
        if (!DimensionManager.isDimensionRegistered(dimension) || !(world.getSaveHandler() instanceof SaveHandler)
            || world.provider instanceof IExtendedHeightProvider
            || CubicRegistry.isRequested(dimension)) return;
        for (int excluded : Config.general.HEIGHT_EXCLUDED_DIMENSIONS) {
            if (excluded == dimension) return;
        }
        HeightRange target = HeightRange.of(0, HEIGHT - 1);
        HeightRange requested = RangeRegistry.forDimension(dimension);
        if (requested != null && !requested.equals(target)) return;
        if (requested == null) ExtendedHeight.register(dimension, 0, HEIGHT - 1);

        // WorldServerMulti still has a temporary WorldInfo here. All dimensions share the overworld's table.
        World root = dimension == 0 ? world : DimensionManager.getWorld(0);
        if (root == null) return;
        WorldInfo info = RangeResolver.rootInfo(root.getWorldInfo());
        if (((ICubicTableHolder) info).eh$getCubicTable()
            .get(dimension) != null) return;
        Map<Integer, HeightRange> table = ((IHeightTableHolder) info).eh$getHeightTable();
        HeightRange old = table.get(dimension);
        if (old != null && old.maxY >= HEIGHT - 1) return;
        File directory = RangeResolver.dimensionDirectory(world);
        if (directory == null || old == null && !RangeResolver.hasSavedChunks(new File(directory, "region"))) return;

        // Existing Anvil section indices are absolute. With no change of origin, the upper slots are simply air.
        // Publish the marker before any chunk can be written at the new height.
        int minY = old == null ? 0 : old.minY;
        HeightRange upgraded = HeightRange.of(minY, HEIGHT - 1);
        Path save = ((SaveHandler) root.getSaveHandler()).getWorldDirectory()
            .toPath();
        try {
            extendMetadata(save, dimension, minY);
        } catch (IOException e) {
            throw new IllegalStateException("Could not persist extended height for dimension " + dimension, e);
        }
        table.put(dimension, upgraded);
        MessTech.LOG.info("Upgraded dimension {} to {} without moving existing Anvil sections", dimension, upgraded);
    }

    static void extendMetadata(Path save, int dimension, int minY) throws IOException {
        Path level = save.resolve("level.dat");
        NBTTagCompound original;
        try (InputStream input = Files.newInputStream(level)) {
            original = CompressedStreamTools.readCompressed(input);
        }
        if (!original.hasKey("Data", 10)) throw new IOException("Missing Data in " + level);
        NBTTagCompound data = original.getCompoundTag("Data");
        String key = IHeightTableHolder.NBT_KEY;
        if (data.hasKey(key) && !data.hasKey(key, 9)) throw new IOException("Invalid height table in " + level);
        NBTTagList heights = data.getTagList(key, 10);
        NBTTagCompound entry = null;
        for (int i = 0; i < heights.tagCount(); i++) {
            NBTTagCompound current = heights.getCompoundTagAt(i);
            if (current.getInteger("Dim") == dimension) {
                if (entry != null || current.getInteger("MinY") != minY || current.getInteger("MaxY") >= HEIGHT)
                    throw new IOException("Conflicting height metadata for dimension " + dimension);
                entry = current;
            }
        }
        if (entry == null) {
            entry = new NBTTagCompound();
            entry.setInteger("Dim", dimension);
            entry.setInteger("MinY", minY);
            heights.appendTag(entry);
        }
        entry.setInteger("MaxY", HEIGHT - 1);
        data.setTag(key, heights);
        Path backup = save.resolve("level.dat.before-messtech-height");
        if (!Files.exists(backup)) Files.copy(level, backup);
        Path temp = Files.createTempFile(save, "messtech-height-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                CompressedStreamTools.writeCompressed(original, out);
            }
            Files.move(temp, level, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @SubscribeEvent
    public void onLoad(WorldEvent.Load event) {
        World world = event.world;
        if (!(world instanceof WorldServer)) return;
        HeightRange range = ExtendedHeight.getRange(world);
        MessTech.LOG.info(
            "Dimension {} ({}): block Y range {}..{}, World.getHeight() = {}",
            world.provider.dimensionId,
            world.provider.getClass()
                .getName(),
            range.minY,
            range.maxY,
            world.getHeight());
    }
}
