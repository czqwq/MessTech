package com.colossalchest2;

import static org.junit.Assert.*;

import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Before;
import org.junit.Test;

import com.colossalchest2.storage.CapacityProfile;
import com.colossalchest2.storage.CompressionFamilies;
import com.colossalchest2.storage.CompressionFamily;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

import tconstruct.api.ExtendedStackLimitHelper;
import tconstruct.tools.gui.ChestSlot;

public class StationInventoryTest {

    private final CoreTile core = new CoreTile();
    private final ItemStack ingot = new ItemStack(new Item());
    private final ItemStack block = new ItemStack(new Item());
    private final StationInventory inventory = new StationInventory(core, core, 1);
    private final ChestSlot slot = new ChestSlot(inventory, 0, 0, 0, 0, 0);

    @Before
    public void form() {
        core.shape = new Shape(0, 0, 0, 3);
        core.storage.forceProfile(CapacityProfile.ofDepth(8));
    }

    @Test
    public void shiftClickCommitsOnlyTheTransferredAmountOnce() {
        core.storage.insert(ingot, 200, false);
        assertTrue(ExtendedStackLimitHelper.hasExtendedStackLimit(slot));
        assertEquals(64, slot.getStack().stackSize);
        slot.getStack().stackSize -= 19;
        slot.onSlotChanged();
        slot.onSlotChanged();
        assertEquals(181, core.getSlotAmount(0));
        assertEquals(64, slot.getStack().stackSize);
        slot.getStack().stackSize = 0;
        slot.putStack(null);
        assertEquals(117, core.getSlotAmount(0));
        assertEquals(32, slot.decrStackSize(32).stackSize);
        assertEquals(85, core.getSlotAmount(0));
    }

    @Test
    public void refillAndPickupUseActualRemainingSpaceAndRespectLocks() {
        core.storage.lockTo(0, ingot);
        assertFalse(slot.isItemValid(block));
        assertNull(slot.getStack());
        slot.putStack(Stacks.copy(ingot, 64));
        core.storage.insert(ingot, 420, false);
        assertEquals(64 + 28, ExtendedStackLimitHelper.getStackLimit(slot, ingot));
        slot.getStack().stackSize += 18;
        slot.onSlotChanged();
        ItemStack merged = slot.getStack();
        merged.stackSize += 10;
        slot.putStack(merged);
        assertEquals(512, core.getSlotAmount(0));
        assertFalse(slot.isItemValid(ingot));
        core.storage.forceProfile(CapacityProfile.ofDepth(1));
        assertEquals(0, ExtendedStackLimitHelper.getStackLimit(slot, ingot));
        assertEquals(64, slot.decrStackSize(64).stackSize);
        assertEquals(448, core.getSlotAmount(0));
    }

    @Test
    public void portRestrictionsAlsoApplyToTheRefillPath() {
        core.filters[0] = ingot;
        core.mode = 1;
        assertEquals(0, ExtendedStackLimitHelper.getStackLimit(slot, block));
        slot.putStack(Stacks.copy(ingot, 17));
        assertNull(slot.getStack());
        assertNull(slot.decrStackSize(1));
        slot.putStack(Stacks.copy(ingot, 9));
        core.mode = 2;
        assertEquals(26, slot.getStack().stackSize);
        assertEquals(0, ExtendedStackLimitHelper.getStackLimit(slot, ingot));
        assertFalse(slot.isItemValid(ingot));
        assertEquals(26, slot.decrStackSize(64).stackSize);
    }

    @Test
    public void filteredExtractionKeepsCompressedRemainders() {
        CompressionFamily family = new CompressionFamily(List.of(block, ingot), new long[] { 9, 1 });
        core.storage.restoreSlot(
            0,
            DeepSlot.of(block, 10, 2, false, false, null)
                .withFamily(family));
        core.storage.setCompression(CompressionFamilies::new);
        core.filters[0] = ingot;
        assertEquals(64, slot.decrStackSize(64).stackSize);
        assertEquals(28, slot.getStack().stackSize);
        assertEquals(3, core.getSlotAmount(0));
        assertEquals(
            1,
            core.storage.getSlot(0)
                .getRemainder());
    }

    @Test
    public void independentWindowsRefreshAndInvalidateWithStructure() {
        ChestTile wall = new ChestTile() {

            @Override
            public CoreTile core() {
                return StationInventoryTest.this.core;
            }
        };
        StationInventory second = new StationInventory(wall, core, 1);
        slot.putStack(Stacks.copy(ingot, 31));
        assertEquals(31, second.getStackInSlot(0).stackSize);
        slot.decrStackSize(11);
        assertEquals(20, second.getStackInSlot(0).stackSize);
        core.shape = null;
        assertNull(second.decrStackSize(0, 20));
        core.shape = new Shape(0, 0, 0, 3);
        core.storage.setSlotCount(2);
        assertFalse(slot.isItemValid(ingot));
        assertNull(slot.getStack());
        assertEquals(20, core.getSlotAmount(0));
    }

    @Test
    public void clientPacketsDoNotWriteThroughToTheCore() {
        StationInventory client = new StationInventory(core, null, 1);
        client.setInventorySlotContents(0, Stacks.copy(ingot, 53));
        assertEquals(12, client.decrStackSize(0, 12).stackSize);
        assertEquals(41, client.getStackInSlot(0).stackSize);
        assertEquals(0, core.getSlotAmount(0));
    }

    @Test
    public void clientMirrorKeepsDeepCountAcrossOrdinaryStackClicks() {
        StationInventory client = new StationInventory(core, null, 1);
        client.setInventorySlotContents(0, Stacks.copy(ingot, 64));
        client.receive(1, 1000);
        client.receive(109, 256);
        client.beginClick();
        try {
            assertEquals(64, client.decrStackSize(0, 64).stackSize);
            assertEquals(936, client.available(0));
            assertEquals(64, client.getStackInSlot(0).stackSize);
            assertEquals(320, client.space(0));
        } finally {
            client.endClick();
        }
        client.receive(1, 27);
        assertEquals(27, client.getStackInSlot(0).stackSize);
    }
}
