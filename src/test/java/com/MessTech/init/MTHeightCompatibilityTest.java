package com.MessTech.init;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagList;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MTHeightCompatibilityTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void normalSavesAndOrdinaryChunksPassThrough() {
        assertNull(MTHeightCompatibility.readTable(new NBTTagCompound()));
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound level = new NBTTagCompound();
        root.setTag("Level", level);
        level.setTag("Sections", list(section(0), section(15)));
        level.setTag("Entities", list(entity(255.99)));
        level.setIntArray("HeightMap", new int[] { 0, 256 });
        assertSame(root, new MTHeightChunk().split(root));
    }

    @Test
    public void dimensionTableIsDetachedAndPreservesExtraFields() {
        NBTTagCompound data = new NBTTagCompound();
        NBTTagCompound dim = new NBTTagCompound();
        dim.setInteger("Dim", 427);
        dim.setInteger("MinY", -64);
        dim.setInteger("MaxY", 1023);
        dim.setString("ThirdParty", "keep");
        data.setTag("ExtendedHeight", list(dim));
        MTHeightCompatibility session = MTHeightCompatibility.readTable(data);
        NBTTagCompound expected = (NBTTagCompound) data.copy();
        dim.setInteger("Dim", 0);
        session.writeTable(data);
        assertEquals(expected, data);
        data.setTag("ExtendedHeight", list(dim, dim));
        assertThrows(IllegalArgumentException.class, () -> MTHeightCompatibility.readTable(data));
    }

    @Test
    public void refuseCubicAndInvalidMetadata() {
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("ExtendedHeightCubic", new NBTTagList());
        assertThrows(IllegalArgumentException.class, () -> MTHeightCompatibility.readTable(data));
        data.removeTag("ExtendedHeightCubic");
        data.setString("ExtendedHeight", "broken");
        assertThrows(IllegalArgumentException.class, () -> MTHeightCompatibility.readTable(data));
        data.setTag("ExtendedHeight", list(new NBTTagCompound()));
        assertThrows(IllegalArgumentException.class, () -> MTHeightCompatibility.readTable(data));
    }

    @Test
    public void repeatSavesKeepHiddenNbtAndVisibleEditsWithoutChangingPendingWrite() {
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound level = new NBTTagCompound();
        root.setTag("Level", level);
        NBTTagCompound chest = at(1000);
        chest.setString("CustomName", "HighChest");
        chest.setTag("Items", list(at(1)));
        NBTTagCompound rider = entity(255);
        rider.setTag("Riding", entity(256));
        level.setTag("Sections", list(section(15), section(-1), section(16), section(63)));
        level.setTag("TileEntities", list(at(255), chest));
        level.setTag("Entities", list(entity(0), entity(-0.2), rider, entity(1023)));
        level.setTag("TileTicks", list(at(256)));
        level.setIntArray("HeightMap", new int[] { 1024, 256, -8, -8 });
        NBTTagCompound original = (NBTTagCompound) root.copy();
        MTHeightChunk hidden = new MTHeightChunk();
        NBTTagCompound visible = hidden.split(root)
            .getCompoundTag("Level");
        assertEquals(list(section(15)), visible.getTag("Sections"));
        assertEquals(list(at(255)), visible.getTag("TileEntities"));
        assertEquals(list(entity(0)), visible.getTag("Entities"));
        assertEquals(
            0,
            visible.getTagList("TileTicks", 10)
                .tagCount());
        assertArrayEquals(new int[] { 256, 256, 0, 0 }, visible.getIntArray("HeightMap"));
        for (int i = 0; i < 2; i++) {
            NBTTagCompound saved = (NBTTagCompound) visible.copy();
            saved.removeTag("TileTicks");
            saved.setTag("TileEntities", list(at(80)));
            int[] live = { 121, 100 + i, 0, 12 };
            saved.setIntArray("HeightMap", live);
            saved.setBoolean("LightPopulated", true);
            hidden.merge(saved);
            assertEquals(level.getTag("Sections"), saved.getTag("Sections"));
            assertEquals(list(at(80), chest), saved.getTag("TileEntities"));
            assertEquals(level.getTag("Entities"), saved.getTag("Entities"));
            assertEquals(level.getTag("TileTicks"), saved.getTag("TileTicks"));
            assertArrayEquals(new int[] { 1024, 100 + i, -8, 12 }, saved.getIntArray("HeightMap"));
            assertFalse(saved.getBoolean("LightPopulated"));
            assertEquals(121, live[0]);
            saved.getTagList("TileEntities", 10)
                .getCompoundTagAt(1)
                .removeTag("Items");
        }
        assertEquals(original, root);
    }

    @Test
    public void backupIncludesMetadataAndNestedDimensions() throws Exception {
        Path save = folder.newFolder("world")
            .toPath();
        Path region = Files.createDirectories(save.resolve("DIM427/region"));
        Files.write(save.resolve("level.dat"), new byte[] { 1, 2 });
        Files.write(region.resolve("r.0.0.mca"), new byte[] { 3, 4, 5 });
        Path backup = MTHeightCompatibility.backup(save);
        assertEquals(
            save.getParent()
                .toRealPath(),
            backup.getParent());
        try (ZipFile zip = new ZipFile(backup.toFile())) {
            assertEquals(
                2,
                zip.getEntry("level.dat")
                    .getSize());
            assertEquals(
                3,
                zip.getEntry("DIM427/region/r.0.0.mca")
                    .getSize());
        }
    }

    private static NBTTagList list(NBTTagCompound... entries) {
        NBTTagList list = new NBTTagList();
        for (NBTTagCompound entry : entries) list.appendTag(entry);
        return list;
    }

    private static NBTTagCompound at(int y) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("y", y);
        return tag;
    }

    private static NBTTagCompound section(int index) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByte("Y", (byte) index);
        tag.setByteArray("ExtraBlockData", new byte[] { (byte) index });
        return tag;
    }

    private static NBTTagCompound entity(double y) {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList pos = new NBTTagList();
        for (double coordinate : new double[] { 0, y, 0 }) pos.appendTag(new NBTTagDouble(coordinate));
        tag.setTag("Pos", pos);
        return tag;
    }
}
