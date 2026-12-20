package com.refinedmods.refinedstorage.legacy.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.RSNode;

public class WorldReturnTest {

    private static final String PENDING = "rsWorldReturn";

    @Test
    public void blockDropRetainsItsOwnCopyOfTheRemainderButConfigDoesNot() {
        RSNode original = new RSNode("constructor");
        ItemStack resource = new ItemStack(new Item(), 7, 42);
        resource.setStackDisplayName("Retained");
        NBTTagCompound pending = RSKeyTest.sampleItem("example:part", resource)
            .write();
        pending.setInteger("amount", 7);
        original.data.setTag(PENDING, pending);
        original.data.setInteger("constructorIndex", 4);
        original.config.setInteger("mode", 1);
        ItemStack block = new ItemStack(new Item());
        block.setStackDisplayName("Panel");
        RSWorld.writeDrop(original, block);
        pending.setInteger("amount", 3);
        assertEquals(
            "Panel",
            block.getTagCompound()
                .getCompoundTag("display")
                .getString("Name"));
        assertEquals(
            7,
            block.getTagCompound()
                .getCompoundTag(PENDING)
                .getInteger("amount"));
        assertFalse(
            block.getTagCompound()
                .hasKey("constructorIndex"));

        RSNode placed = new RSNode("constructor");
        RSWorld.readDrop(placed, block);
        block.getTagCompound()
            .getCompoundTag(PENDING)
            .getCompoundTag("tag")
            .removeTag("display");
        NBTTagCompound restored = placed.data.getCompoundTag(PENDING);
        assertEquals(7, restored.getInteger("amount"));
        assertEquals(42, restored.getInteger("meta"));
        assertEquals(
            "Retained",
            restored.getCompoundTag("tag")
                .getCompoundTag("display")
                .getString("Name"));

        NBTTagCompound config = new NBTTagCompound();
        original.writeConfig(config);
        RSNode configured = new RSNode("constructor");
        configured.readConfig(config);
        assertEquals(1, configured.config.getInteger("mode"));
        assertFalse(configured.data.hasKey(PENDING));
        assertFalse(configured.config.hasKey(PENDING));
        placed.readConfig(config);
        assertEquals(
            7,
            placed.data.getCompoundTag(PENDING)
                .getInteger("amount"));
    }

    @Test
    public void partialFluidReturnSurvivesUnavailableFluidAndRejectsOversizePayloads() {
        ItemStack block = new ItemStack(new Item());
        block.setTagCompound(new NBTTagCompound());
        NBTTagCompound payload = new NBTTagCompound();
        payload.setString("fluid", "unloaded_mod_fluid");
        payload.setInteger("amount", 250);
        block.getTagCompound()
            .setTag(PENDING, payload);
        RSNode placed = new RSNode("destructor");
        RSWorld.readDrop(placed, block);
        assertEquals(payload, placed.data.getCompoundTag(PENDING));

        RSNode other = new RSNode("cable");
        RSWorld.readDrop(other, block);
        assertFalse(other.data.hasKey(PENDING));
        RSNode empty = new RSNode("destructor");
        for (int bad : new int[] { -1, 0, 1001, Integer.MAX_VALUE }) {
            payload.setInteger("amount", bad);
            RSWorld.readDrop(empty, block);
            assertFalse(empty.data.hasKey(PENDING));
        }
        payload.setInteger("amount", 1000);
        RSWorld.readDrop(empty, block);
        assertTrue(empty.data.hasKey(PENDING));
        assertEquals(
            250,
            placed.data.getCompoundTag(PENDING)
                .getInteger("amount"));
    }
}
