package com.MessTech.init;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class MTWorldHeightTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void oldWorldKeepsPlayerSeedAndModDataAcrossSeveralMigrations() throws Exception {
        Path save = folder.getRoot()
            .toPath();
        Path level = save.resolve("level.dat");
        NBTTagCompound root = new NBTTagCompound();
        NBTTagCompound data = new NBTTagCompound();
        NBTTagCompound player = new NBTTagCompound();
        player.setInteger("XpTotal", 12345);
        data.setTag("Player", player);
        data.setLong("RandomSeed", -123456789L);
        root.setTag("Data", data);
        root.setString("FML", "unchanged");
        CompressedStreamTools.writeCompressed(root, Files.newOutputStream(level));
        byte[] original = Files.readAllBytes(level);
        for (int dim : new int[] { 0, -1, 1, 427, 427 }) MTWorldHeight.extendMetadata(save, dim, 0);
        assertArrayEquals(original, Files.readAllBytes(save.resolve("level.dat.before-messtech-height")));
        NBTTagCompound after = CompressedStreamTools.readCompressed(Files.newInputStream(level));
        NBTTagList table = after.getCompoundTag("Data")
            .getTagList("ExtendedHeight", 10);
        assertEquals(4, table.tagCount());
        assertEquals(
            427,
            table.getCompoundTagAt(3)
                .getInteger("Dim"));
        assertEquals(
            1023,
            table.getCompoundTagAt(3)
                .getInteger("MaxY"));
        after.getCompoundTag("Data")
            .removeTag("ExtendedHeight");
        assertEquals(root, after);
    }

    @Test
    public void invalidMetadataIsNotOverwritten() throws Exception {
        Path save = folder.getRoot()
            .toPath();
        Path level = save.resolve("level.dat");
        CompressedStreamTools.writeCompressed(new NBTTagCompound(), Files.newOutputStream(level));
        byte[] original = Files.readAllBytes(level);
        assertThrows(IOException.class, () -> MTWorldHeight.extendMetadata(save, 0, 0));
        assertArrayEquals(original, Files.readAllBytes(level));
    }
}
