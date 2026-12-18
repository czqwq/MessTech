package com.colossalchest2;

import static org.junit.Assert.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class ChestInteractionTest {

    private static ChestSync packet(int id, NBTTagCompound tag) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            new ChestSync(42, id, tag).toBytes(buffer);
            ChestSync received = new ChestSync();
            received.fromBytes(buffer);
            assertFalse(buffer.isReadable());
            return received;
        } finally {
            buffer.release();
        }
    }

    @Test
    public void emptyChestAndSlotUpdatesAreBoundToTheirWindow() {
        ChestView view = new ChestView();
        NBTTagCompound header = new NBTTagCompound();
        header.setInteger("sockets", 5);
        header.setInteger("size", 108);
        ChestSync initial = packet(ChestSync.HEADER, header);
        initial.apply(41, view);
        assertEquals(0, view.size);
        initial.apply(42, view);
        assertEquals(5, view.sockets);
        assertEquals(108, view.size);
        for (DeepSlot slot : view.slots) assertSame(DeepSlot.EMPTY, slot);

        NBTTagCompound update = Stacks.writeSlot(DeepSlot.EMPTY);
        update.setLong("capacity", 1L << 34);
        update.setBoolean("extractOnly", true);
        view.slots[107] = DeepSlot.of(new ItemStack(new Item()), 12);
        packet(107, update).apply(42, view);
        assertSame(DeepSlot.EMPTY, view.slots[107]);
        assertEquals(1L << 34, view.capacities[107]);
        assertTrue(view.extractOnly[107]);

        int[] room = new int[108];
        room[107] = 16;
        NBTTagCompound preview = new NBTTagCompound();
        preview.setIntArray("room", room);
        packet(ChestSync.ROOM, preview).apply(42, view);
        assertEquals(16, view.room[107]);

        view.upgrades[4] = new ItemStack(new Item());
        header.setInteger("size", 9);
        packet(ChestSync.HEADER, header).apply(42, view);
        packet(107, update).apply(42, view);
        assertNull(view.upgrades[4]);
        assertEquals(9, view.size);
        assertFalse(view.extractOnly[107]);
        assertEquals(0, view.capacities[107]);
        assertEquals(0, view.room[107]);
    }

    @Test
    public void spareWallsAndPackedCoresCannotPayForAnEmptyCore() {
        InventoryPlayer inventory = new InventoryPlayer(null);
        Item wall = new Item(), core = new Item();
        inventory.mainInventory[0] = new ItemStack(wall, 26);
        inventory.mainInventory[1] = new ItemStack(core);
        NBTTagCompound data = new NBTTagCompound();
        data.setTag(Stacks.CONTENTS, new NBTTagCompound());
        inventory.mainInventory[1].setTagCompound(data);
        inventory.mainInventory[2] = new ItemStack(new Item());
        CoreTile.MaterialPlan plan = new CoreTile.MaterialPlan(inventory, wall, 25, core);
        assertTrue(plan.missingCore);
        assertFalse(plan.consume(inventory));
        assertEquals(26, inventory.mainInventory[0].stackSize);
        inventory.mainInventory[3] = new ItemStack(core, 2);
        assertTrue(new CoreTile.MaterialPlan(inventory, wall, 25, core).consume(inventory));
        assertEquals(1, inventory.mainInventory[0].stackSize);
        assertSame(data, inventory.mainInventory[1].getTagCompound());
        assertEquals(1, inventory.mainInventory[3].stackSize);
    }

    @Test
    public void missingWallsLeaveCoreUntouchedAndCostsSpanStacks() {
        InventoryPlayer inventory = new InventoryPlayer(null);
        Item wall = new Item(), core = new Item();
        inventory.mainInventory[0] = new ItemStack(core);
        inventory.mainInventory[1] = new ItemStack(wall, 64);
        CoreTile.MaterialPlan plan = new CoreTile.MaterialPlan(inventory, wall, 70, core);
        assertEquals(6, plan.missingWalls);
        assertFalse(plan.consume(inventory));
        assertNotNull(inventory.mainInventory[0]);
        inventory.mainInventory[2] = new ItemStack(wall, 7);
        assertTrue(new CoreTile.MaterialPlan(inventory, wall, 70, core).consume(inventory));
        assertNull(inventory.mainInventory[0]);
        assertNull(inventory.mainInventory[1]);
        assertEquals(1, inventory.mainInventory[2].stackSize);
    }

    @Test
    public void itemNamesUseOnlyLegacySuffixedKeys() throws Exception {
        for (String language : new String[] { "zh_CN", "en_US" }) {
            Properties translations = new Properties();
            String path = "/assets/colossalchests2/lang/" + language + ".lang";
            try (InputStreamReader reader = new InputStreamReader(
                getClass().getResourceAsStream(path),
                StandardCharsets.UTF_8)) {
                translations.load(reader);
            }
            for (String item : new String[] { "upgrade_void", "upgrade_depth", "upgrade_lock", "upgrade_compression",
                "upgrade_bundling", "upgrade_slot_expansion", "material_upgrade_tool" }) {
                String key = "item.colossalchests2." + item;
                assertFalse(translations.containsKey(key));
                assertFalse(
                    translations.getProperty(key + ".name", "")
                        .isEmpty());
            }
            assertTrue(translations.containsKey("item.colossalchests2.material_upgrade_tool.materials"));
        }
    }
}
