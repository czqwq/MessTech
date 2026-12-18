package com.colossalchest2;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.colossalchest2.capability.StorageSignals;
import com.colossalchest2.storage.CapacityProfile;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.CompressionFamilies;
import com.colossalchest2.storage.CompressionFamily;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.DisplayStats;
import com.colossalchest2.storage.Stacks;

public class ChestStorageTest {

    private static class TestCore extends CoreTile {

        long tick;

        TestCore() {
            shape = new Shape(0, 0, 0, 3);
            storage.forceProfile(CapacityProfile.ofDepth(8));
        }

        @Override
        long transferTick() {
            return tick;
        }
    }

    private final ItemStack block = new ItemStack(new Item());
    private final ItemStack ingot = new ItemStack(new Item());

    @Test
    public void filteredComparatorNeedsAnActuallyFullDeepSlot() {
        ChestStorage storage = new ChestStorage(1, CapacityProfile.ofDepth(1L << 19));
        long capacity = (1L << 19) * ingot.getMaxStackSize();
        assertEquals(0, StorageSignals.getComparatorSignal(storage, ingot));
        assertEquals(capacity - 1, storage.insert(ingot, capacity - 1, false));
        assertEquals(14, StorageSignals.getComparatorSignal(storage, ingot));
        assertEquals(1, storage.insert(ingot, 1, false));
        assertEquals(15, StorageSignals.getComparatorSignal(storage, ingot));
    }

    @Test
    public void settersOnlyRemoveTheVisibleRemainderAndAcceptPartialRefunds() {
        TestCore core = new TestCore();
        core.storage.insert(ingot, 200, false);
        assertEquals(64, core.getStackInSlot(1).stackSize);
        core.setInventorySlotContents(1, Stacks.copy(ingot, 53));
        assertEquals(189, core.getSlotAmount(0));
        core.setInventorySlotContents(1, null);
        assertEquals(125, core.getSlotAmount(0));
        core.markDirty();
        ItemStack refund = core.getStackInSlot(1);
        refund.stackSize += 15;
        core.setInventorySlotContents(1, refund);
        assertEquals(140, core.getSlotAmount(0));
        core.setInventorySlotContents(1, refund);
        assertEquals(140, core.getSlotAmount(0));
        core.setInventorySlotContents(1, null);
        core.tick++;
        core.setInventorySlotContents(1, refund);
        assertEquals(76, core.getSlotAmount(0));
    }

    @Test
    public void failedHopperPullRestoresExactLockedSlotEvenWhenOverCapacity() {
        TestCore core = new TestCore();
        core.storage.insert(block, 120, false);
        core.storage.setLocked(0, true);
        core.storage.forceProfile(CapacityProfile.ofDepth(1));
        DeepSlot before = core.storage.getSlot(0);
        ItemStack previous = core.getStackInSlot(1);
        assertEquals(1, core.decrStackSize(1, 1).stackSize);
        assertEquals(119, core.getSlotAmount(0));
        core.setInventorySlotContents(1, previous);
        assertSame(before, core.storage.getSlot(0));
        assertTrue(core.storage.isExtractOnly(0));
        core.decrStackSize(1, 1);
        core.markDirty();
        core.setInventorySlotContents(1, previous);
        assertEquals(119, core.getSlotAmount(0));
    }

    @Test
    public void oldCompressionChainSupportsDisplayAndFilteredOutputAfterRecipeRemoval() {
        TestCore core = new TestCore();
        CompressionFamily old = new CompressionFamily(List.of(block, ingot), new long[] { 9, 1 });
        core.storage.restoreSlot(
            0,
            DeepSlot.of(block, 1, 2, false, false, ingot)
                .withFamily(old));
        core.storage.setCompression(CompressionFamilies::new);
        assertTrue(core.storage.isExtractOnly(0));
        assertEquals(0, core.storage.insert(0, block, 1, false));
        core.filters[0] = ingot;
        assertEquals(11, core.getStackInSlot(1).stackSize);
        assertEquals(
            11,
            DisplayStats.of(core.storage, ingot)
                .count());
        assertEquals(
            9 * 512,
            DisplayStats.of(core.storage, ingot)
                .capacity());
        core.setInventorySlotContents(1, Stacks.copy(ingot, 2));
        assertEquals(0, core.getSlotAmount(0));
        assertEquals(1, StorageSignals.getComparatorSignal(core.storage));
        assertEquals(2, core.storage.extract(ingot, 64, true));
        assertEquals(2, core.storage.extract(ingot, 64, false));
        assertEquals(0, StorageSignals.getComparatorSignal(core.storage));
    }

    @Test
    public void reducedSlotLimitDoesNotDeleteOrRefillOccupiedOverflowSlots() {
        ChestStorage storage = new ChestStorage(3, CapacityProfile.ofDepth(1));
        storage.insert(2, ingot, 19, false);
        storage.setSlotLimit(2);
        assertFalse(
            storage.setSlotCount(2)
                .isOk());
        assertEquals(19, storage.getSlotAmount(2));
        assertTrue(storage.isExtractOnly(2));
        assertEquals(0, storage.insert(2, ingot, 1, false));
        assertEquals(19, storage.extract(2, 64, false));
        assertTrue(
            storage.setSlotCount(2)
                .isOk());
        assertEquals(2, storage.getSlotCount());
    }

    @Test
    public void voidSimulationMatchesCommitAndRespectsFilters() {
        ChestStorage storage = new ChestStorage(2, CapacityProfile.ofDepth(1));
        storage.insert(0, ingot, 60, false);
        storage.setVoiding(0, true);
        assertEquals(12, storage.insertAutomated(0, ingot, 12, true));
        assertEquals(60, storage.getSlotAmount(0));
        assertEquals(12, storage.insertAutomated(0, ingot, 12, false));
        assertEquals(64, storage.getSlotAmount(0));
        assertEquals(0, storage.getSlotAmount(1));
        storage.setInsertFilter(item -> false);
        assertEquals(0, storage.insertAutomated(ingot, 3, false, true));
        assertEquals(0, storage.insertAutomated(0, ingot, 3, false));
        storage.setInsertFilter(item -> true);
        assertEquals(6, storage.insert(ingot, 6, false));
        assertEquals(6, storage.getSlotAmount(1));
        assertEquals(0, storage.insertAutomated(0, ingot, 6, true));
        assertEquals(0, storage.insertAutomated(0, ingot, 6, false));
    }

    @Test
    public void nestedCoresAndOversizedPreviewsLeaveStoredTagsIntact() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagCompound nested = new NBTTagCompound();
        nested.setTag(Stacks.CONTENTS, new NBTTagCompound());
        tag.setTag("child", nested);
        block.setTagCompound(tag);
        assertFalse(Stacks.canStore(block));
        tag.removeTag("child");
        tag.setByteArray("large", new byte[524288]);
        NBTTagCompound view = Stacks.writeSlot(DeepSlot.of(block, 5));
        assertFalse(PackedCores.fitsPacket(view));
        PackedCores.simplify(view, "type");
        assertTrue(PackedCores.fitsPacket(view));
        assertEquals(
            524288,
            block.getTagCompound()
                .getByteArray("large").length);
    }

    @Test
    public void dragPreviewAndCommitUseTheSameRounding() {
        LinkedHashSet<Integer> order = new LinkedHashSet<>(Arrays.asList(2, 1, 0));
        int[] counts = new int[3];
        int left = ChestContainer.spread(order, 10, false, (i, n) -> counts[i] = Math.min(i == 1 ? 1 : 8, n));
        assertEquals(3, left);
        assertArrayEquals(new int[] { 3, 1, 3 }, counts);
        assertEquals(0, ChestContainer.spread(order, 2, true, (i, n) -> n));
    }
}
