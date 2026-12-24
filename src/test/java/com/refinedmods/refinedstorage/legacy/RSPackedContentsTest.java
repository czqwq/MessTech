package com.refinedmods.refinedstorage.legacy;

import static org.junit.Assert.*;

import java.util.Random;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.RegistryNamespaced;

import org.junit.Test;

public class RSPackedContentsTest {

    private final RegistryNamespaced items = new RegistryNamespaced();
    private final Item disk = new RSItem("1k_storage_disk");
    private final Item upgrade = new RSItem("speed_upgrade");
    private final ItemStack drop = new ItemStack(new Item());

    public RSPackedContentsTest() {
        items.addObject(45001, "refinedstorage:1k_storage_disk", disk);
        items.addObject(45002, "refinedstorage:speed_upgrade", upgrade);
    }

    @Test
    public void preservesOutputSlotsUpgradesReferencesAndSettings() {
        RSNode node = new RSNode("disk_interface");
        ItemStack stored = new ItemStack(disk);
        stored.setTagCompound(new NBTTagCompound());
        stored.getTagCompound()
            .setString("rsStorage", "original");
        node.setInventorySlotContents(5, stored);
        node.setInventorySlotContents(8, new ItemStack(upgrade));
        drop.setTagCompound(new NBTTagCompound());
        drop.getTagCompound()
            .setTag("Settings", new NBTTagCompound());
        assertEquals(0, RSPackedContents.pack(node, drop, items));
        assertTrue(
            drop.getTagCompound()
                .hasKey("Settings"));
        ItemStack[] restored = RSPackedContents.decode(node.id, drop.getTagCompound(), items);
        assertTrue(ItemStack.areItemStacksEqual(stored, restored[5]));
        assertNull(restored[0]);
        assertSame(upgrade, restored[8].getItem());
        assertNull(RSPackedContents.decode(node.id, drop.getTagCompound(), new RegistryNamespaced()));
        assertNull(RSPackedContents.decode("disk_drive", drop.getTagCompound(), items));
    }

    @Test
    public void oversizedItemFallsBackToLooseDropsWithoutPartialPacking() {
        RSNode node = new RSNode("disk_drive");
        node.setInventorySlotContents(0, new ItemStack(disk));
        ItemStack large = new ItemStack(disk);
        byte[] data = new byte[32768];
        new Random(12).nextBytes(data);
        large.setTagCompound(new NBTTagCompound());
        large.getTagCompound()
            .setByteArray("data", data);
        node.setInventorySlotContents(7, large);
        assertEquals(8, RSPackedContents.pack(node, drop, items));
        assertFalse(RSPackedContents.present(drop));
        assertSame(large, node.getStackInSlot(7));
    }

    @Test
    public void interfaceOnlyPacksUpgrades() {
        RSNode node = new RSNode("interface");
        node.setInventorySlotContents(0, new ItemStack(disk));
        assertEquals(19, RSPackedContents.pack(node, drop, items));
        assertFalse(RSPackedContents.present(drop));
        assertEquals(18, RSPackedContents.firstSlot(node.id));
        assertEquals(9, RSPackedContents.firstSlot("crafting_grid"));
        assertEquals(19, RSPackedContents.firstSlot("security_manager"));
    }
}
