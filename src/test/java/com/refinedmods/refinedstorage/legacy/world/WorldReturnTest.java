package com.refinedmods.refinedstorage.legacy.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;

public class WorldReturnTest {

    private static final String PENDING = "rsWorldReturn";

    private static final class TestPanel extends RSNode {

        private int drops;
        private ItemStack last;

        TestPanel() {
            super("constructor");
        }

        @Override
        public boolean online() {
            return true;
        }

        @Override
        public void drop(ItemStack stack) {
            drops++;
            last = stack;
        }
    }

    @Test
    public void breakDuringRefundDropsOnlyTheSettledBalance() {
        TestPanel panel = new TestPanel();
        NBTTagCompound pending = new NBTTagCompound();
        pending.setString("fluid", "example");
        pending.setInteger("amount", 1000);
        panel.data.setTag(PENDING, pending);
        ItemStack drop = new ItemStack(new Item());
        drop.setStackDisplayName("Retained");
        try (RSWorld.PanelDrop ignored = new RSWorld.PanelDrop(panel)) {
            RSWorld.writeDrop(panel, drop);
            assertFalse(
                drop.getTagCompound()
                    .hasKey(PENDING));
            assertTrue(RSWorld.deferDrop(panel, drop, false));
            assertFalse(RSWorld.deferDrop(new TestPanel(), drop, false));
            assertEquals(0, panel.drops);
            pending.setInteger("amount", 250);
        }
        assertEquals(1, panel.drops);
        assertSame(drop, panel.last);
        assertEquals(
            250,
            drop.getTagCompound()
                .getCompoundTag(PENDING)
                .getInteger("amount"));
        assertFalse(RSWorld.deferDrop(panel, drop, false));
    }

    @Test
    public void creativeBreakKeepsAReceiverForLateFluidRefundsButNoEmptyBlock() {
        TestPanel panel = new TestPanel();
        try (RSWorld.PanelDrop ignored = new RSWorld.PanelDrop(panel)) {
            assertTrue(RSWorld.deferDrop(panel, new ItemStack(new Item()), true));
        }
        assertEquals(0, panel.drops);
        try (RSWorld.PanelDrop ignored = new RSWorld.PanelDrop(panel)) {
            assertTrue(RSWorld.deferDrop(panel, new ItemStack(new Item()), true));
            NBTTagCompound pending = new NBTTagCompound();
            pending.setString("fluid", "example");
            pending.setInteger("amount", 1000);
            panel.data.setTag(PENDING, pending);
        }
        assertEquals(1, panel.drops);
        assertEquals(
            1000,
            panel.last.getTagCompound()
                .getCompoundTag(PENDING)
                .getInteger("amount"));
    }

    @Test
    public void completedRefundLeavesNoCopyOnTheBrokenPanel() {
        TestPanel panel = new TestPanel();
        ItemStack drop = new ItemStack(new Item());
        panel.data.setTag(
            PENDING,
            RSKeyTest.sampleItem("example:part")
                .write());
        panel.data.getCompoundTag(PENDING)
            .setInteger("amount", 4);
        try (RSWorld.PanelDrop ignored = new RSWorld.PanelDrop(panel)) {
            RSWorld.writeDrop(panel, drop);
            assertTrue(RSWorld.deferDrop(panel, drop, false));
            panel.data.removeTag(PENDING);
        }
        assertEquals(1, panel.drops);
        assertFalse(panel.last.hasTagCompound());
    }

    @Test
    public void filterResultsAreLocalToTheirOriginalSlotAndResource() {
        RSNode panel = new TestPanel();
        RSKey original = RSKeyTest.sampleItem("example:part", new ItemStack(new Item()));
        panel.filters[6] = original;
        panel.filters[7] = original;
        RSAutomation.result(panel, 6, RSAutomation.CRAFTING);
        assertEquals(3, RSWorld.constructorState(panel, 6));
        assertEquals(0, RSWorld.constructorState(panel, 7));
        assertEquals(0, RSWorld.constructorState(panel, -1));
        assertEquals(0, RSWorld.constructorState(panel, 9));
        panel.filters[6] = RSKeyTest.sampleItem("example:other", new ItemStack(new Item()));
        assertEquals(0, RSWorld.constructorState(panel, 6));
        panel.filters[6] = null;
        assertEquals(0, RSWorld.constructorState(panel, 6));
        panel.data.setTag(PENDING, new NBTTagCompound());
        RSAutomation.result(panel, 7, RSAutomation.RETURN_BLOCKED);
        assertEquals(5, RSWorld.constructorState(panel, 7));
        panel.data.removeTag(PENDING);
        assertEquals(0, RSWorld.constructorState(panel, 7));
    }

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
        payload.setString("item", "example:item");
        payload.setInteger("amount", 500);
        RSWorld.readDrop(empty, block);
        assertFalse(empty.data.hasKey(PENDING));
        payload.removeTag("item");
        payload.setInteger("amount", 1000);
        RSWorld.readDrop(empty, block);
        assertTrue(empty.data.hasKey(PENDING));
        assertEquals(
            250,
            placed.data.getCompoundTag(PENDING)
                .getInteger("amount"));
    }
}
