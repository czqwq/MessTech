package com.refinedmods.refinedstorage.legacy.external;

import static com.refinedmods.refinedstorage.legacy.RSKeyTest.sampleItem;
import static org.junit.Assert.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import com.colossalchest2.storage.CapacityProfile;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.Stacks;
import com.gtnewhorizon.gtnhlib.item.AbstractInventoryIterator;
import com.gtnewhorizon.gtnhlib.item.ImmutableItemStack;
import com.gtnewhorizon.gtnhlib.item.InventoryIterator;
import com.gtnewhorizon.gtnhlib.item.SimpleItemIO;
import com.refinedmods.refinedstorage.legacy.RSKey;

public class BulkAccessTest {

    private static final List<ItemAccess> SINGLE = Collections.emptyList();
    private final RSKey first = sampleItem("example:first");
    private final RSKey second = sampleItem("example:second");

    @Test
    public void colossalChestExpandsOnlyTheVisibleStackAndCountsTheCoreOnce() {
        ChestStorage storage = new ChestStorage(2, CapacityProfile.ofDepth(Integer.MAX_VALUE));
        ItemAccess a = new ItemAccess(new DeepPort(storage), 2, storage);
        ItemAccess b = new ItemAccess(new DeepPort(storage), 3, storage);
        long quantity = (long) Integer.MAX_VALUE + 91;
        assertEquals(quantity, a.insert(first, quantity, false, SINGLE, null));
        assertEquals(0, a.count(first, false));
        assertEquals(quantity, a.insert(first, quantity, true, SINGLE, null));
        assertEquals(quantity, a.count(first, false));
        assertEquals(0, b.extract(null, first, quantity, false, Collections.singletonList(a)));
        assertEquals(0, b.insert(first, 1, false, Collections.singletonList(a), null));
        assertEquals(quantity, b.extract(null, first, quantity, false, SINGLE));
        assertEquals(quantity, a.count(first, false));
        assertEquals(quantity, b.extract(null, first, Long.MAX_VALUE, true, SINGLE));
        assertEquals(0, a.count(first, false));
    }

    @Test
    public void colossalChestPreflightNeverReservesAnEmptySlotTwice() {
        ChestStorage storage = new ChestStorage(1, CapacityProfile.ofDepth(8));
        ItemAccess access = new ItemAccess(new DeepPort(storage), 3, storage);
        Map<Integer, ItemStack> reserve = new HashMap<>();
        assertEquals(200, access.insert(first, 200, false, SINGLE, reserve));
        assertEquals(0, access.insert(second, 1, false, SINGLE, reserve));
        assertEquals(0, storage.getSlotAmount(0));
        storage.setInsertFilter(first::sameItem);
        assertEquals(0, access.insert(second, 1, true, SINGLE, null));
    }

    @Test
    public void digitalChestAddsBulkExactlyOnceAndRespectsInputAndOutputSides() {
        DigitalBuffer buffers = new DigitalBuffer();
        buffers.setInventorySlotContents(1, first.item(64));
        DigitalChestAccess bulk = new DigitalChestAccess(new DigitalStorage());
        ItemAccess top = new ItemAccess(buffers, 1, null, bulk);
        ItemAccess bottom = new ItemAccess(buffers, 0, null, bulk);
        assertEquals(0, bottom.insert(first, 15, true, SINGLE, null));
        assertEquals(Integer.MAX_VALUE, top.insert(first, Long.MAX_VALUE, false, SINGLE, null));
        assertEquals(64, top.count(first, false));
        assertEquals(Integer.MAX_VALUE, top.insert(first, Long.MAX_VALUE, true, SINGLE, null));
        long quantity = (long) Integer.MAX_VALUE + 64;
        assertEquals(quantity, bottom.count(first, false));
        assertEquals(0, top.insert(second, 1, true, SINGLE, null));
        assertEquals(0, top.extract(null, first, quantity, true, SINGLE));
        assertEquals(0, bottom.extract(null, first, quantity, false, Collections.singletonList(bottom)));
        assertEquals(quantity, bottom.extract(null, first, quantity, false, Collections.singletonList(top)));
        assertEquals(quantity, bottom.extract(null, first, quantity, true, SINGLE));
        assertEquals(0, bottom.count(first, false));
    }

    private static final class DeepPort extends InventoryBasic {

        private final ChestStorage storage;

        private DeepPort(ChestStorage storage) {
            super("deep", false, storage.getSlotCount() + 1);
            this.storage = storage;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            if (slot == 0) return null;
            ItemStack type = storage.getExtractionType(slot - 1);
            return type == null ? null : Stacks.copy(type, (int) Math.min(64, storage.getAvailable(slot - 1, type)));
        }

        @Override
        public boolean isItemValidForSlot(int slot, ItemStack stack) {
            return slot == 0 && storage.canFit(stack);
        }
    }

    private static final class DigitalBuffer extends InventoryBasic implements ISidedInventory {

        private DigitalBuffer() {
            super("digital", false, 2);
        }

        @Override
        public int[] getAccessibleSlotsFromSide(int side) {
            return new int[] { 0, 1 };
        }

        @Override
        public boolean canInsertItem(int slot, ItemStack stack, int side) {
            return side == 1 && slot == 0;
        }

        @Override
        public boolean canExtractItem(int slot, ItemStack stack, int side) {
            return side == 0 && slot == 1;
        }
    }

    /** GT's first iterator entry is bulk storage. The next entry would duplicate the extraction buffer. */
    private final class DigitalStorage extends SimpleItemIO {

        private int stored;

        @Override
        protected InventoryIterator iterator(int[] allowedSlots) {
            return view(false);
        }

        @Override
        public InventoryIterator simulatedSinkIterator() {
            return view(true);
        }

        private InventoryIterator view(boolean simulate) {
            return new AbstractInventoryIterator(new int[] { 0, 1 }) {

                @Override
                protected ItemStack getStackInSlot(int slot) {
                    assertEquals(0, slot);
                    return stored == 0 ? null : first.item(stored);
                }

                @Override
                public ItemStack extract(int amount, boolean forced) {
                    assertFalse(forced);
                    int take = Math.min(amount, stored);
                    if (!simulate) stored -= take;
                    return first.item(take);
                }

                @Override
                public int insert(ImmutableItemStack stack, boolean forced) {
                    assertFalse(forced);
                    int moved = Math.min(Integer.MAX_VALUE - stored, stack.getStackSize());
                    if (!simulate) stored += moved;
                    return stack.getStackSize() - moved;
                }
            };
        }
    }
}
