package com.refinedmods.refinedstorage.legacy.external;

import static com.refinedmods.refinedstorage.legacy.RSKeyTest.sampleItem;
import static org.junit.Assert.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKey;

/** Exercise standalone legacy slot contracts without creating a world or registering global items. */
public class ItemAccessTest {

    private static final List<ItemAccess> SINGLE = Collections.emptyList();

    private final RSKey first = sampleItem("example:first");
    private final RSKey second = sampleItem("example:second");

    @Test
    public void mergeBeforeEmptyRespectsLimitsAndSimulationDoesNotMutateLiveStacks() {
        RSKey component = sampleItem("example:component", new ItemStack(new Item().setMaxStackSize(16)));
        InventoryBasic inventory = new InventoryBasic("test", false, 3);
        ItemStack original = component.item(15);
        inventory.setInventorySlotContents(2, original);
        ItemAccess slots = new ItemAccess(inventory, 3);
        assertEquals(33, slots.insert(component, Long.MAX_VALUE, false, SINGLE, null));
        assertNull(inventory.getStackInSlot(0));
        assertSame(original, inventory.getStackInSlot(2));
        assertEquals(15, original.stackSize);
        assertEquals(2, slots.insert(component, 2, true, SINGLE, null));
        assertEquals(1, inventory.getStackInSlot(0).stackSize);
        assertEquals(16, inventory.getStackInSlot(2).stackSize);
        assertNull(inventory.getStackInSlot(1));
        assertEquals(15, original.stackSize);
        assertEquals(17, slots.extract(null, component, Long.MAX_VALUE, false, SINGLE));
        assertEquals(17, slots.count(component, false));
        assertEquals(17, slots.extract(null, component, Long.MAX_VALUE, true, SINGLE));
        assertEquals(0, slots.count(component, false));
    }

    @Test
    public void doubleChestUsesEachHalfExactlyOnce() {
        InventoryBasic left = new InventoryBasic("left", false, 27);
        InventoryBasic right = new InventoryBasic("right", false, 27);
        InventoryLargeChest pair = new InventoryLargeChest("pair", left, right);
        ItemAccess primary = new ItemAccess(pair, 2);
        ItemAccess other = new ItemAccess(pair, 5);
        List<ItemAccess> preferred = Collections.singletonList(primary);
        assertEquals(54L * 64, primary.insert(first, Long.MAX_VALUE, false, SINGLE, null));
        assertEquals(0, other.insert(first, Long.MAX_VALUE, false, preferred, null));
        assertEquals(27L * 64 + 2, primary.insert(first, 27L * 64 + 2, true, SINGLE, null));
        assertEquals(64, left.getStackInSlot(26).stackSize);
        assertEquals(2, right.getStackInSlot(0).stackSize);
        assertEquals(0, other.extract(null, first, 64, true, preferred));
        assertEquals(27L * 64 + 2, primary.extract(null, first, Long.MAX_VALUE, true, SINGLE));
        assertNull(left.getStackInSlot(26));
        assertNull(right.getStackInSlot(0));
    }

    @Test
    public void automationNeverOverwritesDifferentNbtOrGhostVariants() {
        Item item = new Item().setHasSubtypes(true);
        ItemStack sample = new ItemStack(item, 1, 53);
        sample.setTagCompound(new NBTTagCompound());
        sample.getTagCompound()
            .setString("tag", "A");
        RSKey key = sampleItem("example:typed", sample);
        InventoryBasic inventory = new InventoryBasic("test", false, 2);
        ItemStack otherTag = key.item(31);
        otherTag.getTagCompound()
            .setString("tag", "B");
        inventory.setInventorySlotContents(0, otherTag);
        inventory.setInventorySlotContents(1, new ItemStack(item, 0, 54));
        ItemAccess slots = new ItemAccess(inventory, 1);
        assertEquals(0, slots.insert(key, 1, true, SINGLE, null));
        assertEquals(0, slots.extract(null, key, 64, true, SINGLE));
        assertSame(otherTag, inventory.getStackInSlot(0));
        assertEquals(
            54,
            inventory.getStackInSlot(1)
                .getItemDamage());
        inventory.setInventorySlotContents(1, key.item(0));
        assertEquals(7, slots.insert(key, 7, true, SINGLE, null));
        assertEquals(7, slots.count(key, false));
        assertEquals(31, otherTag.stackSize);
    }

    @Test
    public void respectingSidesInvalidIndicesRepeatedSlotsAndLimitedPorts() {
        Port inventory = new Port();
        ItemAccess top = new ItemAccess(inventory, 1);
        ItemAccess bottom = new ItemAccess(inventory, 0);
        ItemAccess side = new ItemAccess(inventory, 3);
        assertFalse(side.exposed());
        assertEquals(0, side.insert(first, 1, false, SINGLE, null));
        assertEquals(0, bottom.insert(first, 1, true, SINGLE, null));
        assertEquals(5, top.insert(first, Long.MAX_VALUE, false, SINGLE, null));
        assertEquals(0, top.count(null, false));
        assertEquals(5, top.insert(first, Long.MAX_VALUE, true, SINGLE, null));
        assertEquals(5, top.count(first, false));
        assertEquals(0, top.extract(null, first, Long.MAX_VALUE, true, SINGLE));
        assertEquals(5, bottom.extract(null, first, Long.MAX_VALUE, false, Collections.singletonList(top)));
        assertEquals(5, bottom.extract(null, first, Long.MAX_VALUE, true, Collections.singletonList(top)));
        assertEquals(0, bottom.count(null, false));
    }

    @Test
    public void batchPreflightReservesSharedEmptySlotsWithoutMutatingTheMachine() {
        InventoryBasic inventory = new InventoryBasic("test", false, 2);
        inventory.setInventorySlotContents(0, first.item(48));
        ItemAccess slots = new ItemAccess(inventory, 2);
        Map<Integer, ItemStack> reserved = new HashMap<>();
        assertEquals(16, slots.insert(first, 16, false, SINGLE, reserved));
        assertEquals(1, slots.insert(first, 1, false, SINGLE, reserved));
        assertEquals(0, slots.insert(second, 1, false, SINGLE, reserved));
        assertEquals(63, slots.insert(first, 64, false, SINGLE, reserved));
        assertEquals(48, inventory.getStackInSlot(0).stackSize);
        assertNull(inventory.getStackInSlot(1));
    }

    @Test
    public void writeOnlyPortsCanConsumeAnAcceptedStackImmediately() {
        InventoryBasic sink = new InventoryBasic("sink", false, 1) {

            @Override
            public void setInventorySlotContents(int slot, ItemStack stack) {
                stack.stackSize = 0;
            }
        };
        assertEquals(64, new ItemAccess(sink, 3).insert(first, 64, true, SINGLE, null));
        assertNull(sink.getStackInSlot(0));
    }

    @Test
    public void voidingRequiresAnExposedSlotAndOnlyChangesTheReportedRemainder() {
        ItemAccess closed = new ItemAccess(new Port(), 4);
        assertEquals(0, closed.insert(first, 9, true, SINGLE, null, true));
        InventoryBasic inventory = new InventoryBasic("test", false, 1);
        inventory.setInventorySlotContents(0, first.item(62));
        ItemAccess slots = new ItemAccess(inventory, 0);
        assertEquals(2, slots.insert(first, 9, false, SINGLE, null));
        assertEquals(9, slots.insert(first, 9, false, SINGLE, null, true));
        assertEquals(62, slots.count(first, false));
        assertEquals(9, slots.insert(first, 9, true, SINGLE, null, true));
        assertEquals(64, slots.count(first, false));
    }

    private static final class Port extends InventoryBasic implements ISidedInventory {

        private Port() {
            super("test", false, 3);
        }

        @Override
        public int[] getAccessibleSlotsFromSide(int side) {
            return side < 2 ? new int[] { -1, 1, 1, 2, 3 } : null;
        }

        @Override
        public boolean canInsertItem(int slot, ItemStack stack, int side) {
            return side == 1 && stack.stackSize <= 5;
        }

        @Override
        public boolean isItemValidForSlot(int slot, ItemStack stack) {
            return slot == 1;
        }

        @Override
        public boolean canExtractItem(int slot, ItemStack stack, int side) {
            return side == 0;
        }
    }
}
