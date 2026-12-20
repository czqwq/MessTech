/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.world;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.inventory.ISidedInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

public class ItemsTest {

    private static final Consumer<ItemStack> NO_OVERFLOW = stack -> fail("unexpected remainder " + stack.stackSize);
    private final Item input = new Item();
    private final Item other = new Item();

    private final InventoryBasic source = new InventoryBasic("source", false, 3);
    private final InventoryBasic target = new InventoryBasic("target", false, 3);

    private static int move(InventoryBasic source, int from, InventoryBasic target, int to, int count) {
        return Items.transfer(
            Collections.singletonList(Items.internal(source)),
            from,
            Collections.singletonList(Items.internal(target)),
            to,
            0,
            count,
            NO_OVERFLOW);
    }

    @Test
    public void unifiedItemsAreNotRefundedWhenTheMachineRewritesTheirId() {
        InventoryBasic machine = new InventoryBasic("unifier", false, 1) {

            @Override
            public void setInventorySlotContents(int slot, ItemStack stack) {
                super.setInventorySlotContents(slot, new ItemStack(other, stack.stackSize));
            }
        };
        source.setInventorySlotContents(0, new ItemStack(input, 16));
        assertEquals(9, move(source, 0, machine, 0, 9));
        assertEquals(7, source.getStackInSlot(0).stackSize);
        assertSame(
            other,
            machine.getStackInSlot(0)
                .getItem());
        assertEquals(9, machine.getStackInSlot(0).stackSize);
    }

    @Test
    public void partialWritesOnlyRefundTheUnacceptedAmount() {
        InventoryBasic machine = new InventoryBasic("limiter", false, 1) {

            @Override
            public void setInventorySlotContents(int slot, ItemStack stack) {
                stack.stackSize = Math.min(5, stack.stackSize);
                stack.setTagCompound(new NBTTagCompound());
                super.setInventorySlotContents(slot, stack);
            }
        };
        source.setInventorySlotContents(0, new ItemStack(input, 12));
        assertEquals(5, move(source, 0, machine, 0, 11));
        assertEquals(7, source.getStackInSlot(0).stackSize);
        assertFalse(
            source.getStackInSlot(0)
                .hasTagCompound());
        assertEquals(5, machine.getStackInSlot(0).stackSize);
        assertTrue(
            machine.getStackInSlot(0)
                .hasTagCompound());
    }

    @Test
    public void postWriteExceptionDoesNotDuplicateCommittedContents() {
        InventoryBasic machine = new InventoryBasic("listener", false, 1) {

            @Override
            public void setInventorySlotContents(int slot, ItemStack stack) {
                super.setInventorySlotContents(slot, stack);
                throw new IllegalStateException("listener failed after insert");
            }
        };
        source.setInventorySlotContents(0, new ItemStack(input, 5));
        assertEquals(5, move(source, 0, machine, 0, 5));
        assertNull(source.getStackInSlot(0));
        assertEquals(5, machine.getStackInSlot(0).stackSize);
    }

    @Test
    public void disappearingTargetAndUnwritableSourcePreserveTheRemainder() {
        source.setInventorySlotContents(0, new ItemStack(input, 3));
        Items.Inventory disappearing = new Items.Inventory(source, null, () -> source.getStackInSlot(0) != null);
        Items.Inventory noWrite = new Items.Inventory(target, null, () -> false);
        List<ItemStack> pending = new ArrayList<>();
        assertEquals(0, Items.transferPhysical(disappearing, 0, noWrite, 0, 0, 3, pending::add));
        assertEquals(1, pending.size());
        assertEquals(3, pending.get(0).stackSize);
        assertNull(source.getStackInSlot(0));
        assertNull(target.getStackInSlot(0));
    }

    @Test
    public void failedTargetChecksRestoreTheOriginalOutputSlot() {
        InventoryBasic machine = new InventoryBasic("broken", false, 1) {

            @Override
            public boolean isItemValidForSlot(int index, ItemStack stack) {
                if (source.getStackInSlot(0) == null) throw new IllegalStateException("removed target");
                return true;
            }
        };
        source.setInventorySlotContents(0, new ItemStack(input, 3));
        assertThrows(IllegalStateException.class, () -> move(source, 0, machine, 0, 3));
        assertEquals(3, source.getStackInSlot(0).stackSize);
        assertNull(machine.getStackInSlot(0));
    }

    @Test
    public void physicalSlotsAndFaceRelativeSlotsAreDistinct() {
        Sided machine = new Sided();
        machine.setInventorySlotContents(0, new ItemStack(other, 4));
        machine.setInventorySlotContents(2, new ItemStack(input, 8));
        Items.Inventory port = new Items.Inventory(machine, ForgeDirection.NORTH);
        assertEquals(4, port.physicalSize());
        assertEquals(2, port.size());
        assertSame(
            input,
            port.peek(0)
                .getItem());
        assertSame(
            other,
            port.physicalStack(0)
                .getItem());
        assertEquals(Items.HIDDEN, port.visibleSlot(0));
        assertEquals(0, port.visibleSlot(2));
        assertThrows(IllegalArgumentException.class, () -> port.visibleSlot(4));
        assertEquals(0, Items.transferPhysical(port, 0, Items.internal(target), 0, 0, 3, NO_OVERFLOW));
        assertEquals(0, Items.transferPhysical(port, 1, Items.internal(target), 0, 0, 3, NO_OVERFLOW));
        assertEquals(3, Items.transferPhysical(port, 2, Items.internal(target), 0, 0, 3, NO_OVERFLOW));
        assertEquals(5, machine.getStackInSlot(2).stackSize);
        assertEquals(4, machine.getStackInSlot(0).stackSize);
        assertEquals(0, Items.transferPhysical(Items.internal(target), 0, port, 2, 0, 3, NO_OVERFLOW));
        assertEquals(3, Items.transferPhysical(Items.internal(target), 0, port, 1, 0, 3, NO_OVERFLOW));
        assertEquals(3, machine.getStackInSlot(1).stackSize);
        assertEquals(0, new Items.Inventory(machine, ForgeDirection.SOUTH).size());
    }

    @Test
    public void oc1SpreadsOneSourceStackAcrossSlotsWithoutExceedingTheRequest() {
        source.setInventorySlotContents(0, new ItemStack(input, 32));
        target.setInventorySlotContents(1, new ItemStack(input, 61));
        target.setInventorySlotContents(2, new ItemStack(input, 60));
        assertEquals(
            10,
            Items.transferPhysical(
                Items.internal(source),
                Items.ANY,
                Items.internal(target),
                Items.ANY,
                0,
                10,
                NO_OVERFLOW));
        assertEquals(22, source.getStackInSlot(0).stackSize);
        assertEquals(3, target.getStackInSlot(0).stackSize);
        assertEquals(64, target.getStackInSlot(1).stackSize);
        assertEquals(64, target.getStackInSlot(2).stackSize);
    }

    @Test
    public void oc2StopsAfterOneDestinationAndSkipsTheSameSlot() {
        source.setInventorySlotContents(0, new ItemStack(input, 32));
        target.setInventorySlotContents(1, new ItemStack(input, 61));
        assertEquals(3, move(source, Items.ANY, target, Items.ANY, 10));
        assertEquals(29, source.getStackInSlot(0).stackSize);
        assertNull(target.getStackInSlot(0));
        assertEquals(64, target.getStackInSlot(1).stackSize);
        assertEquals(0, move(source, 0, source, 0, 10));
        assertEquals(29, source.getStackInSlot(0).stackSize);
    }

    @Test
    public void ghostsAndDifferentTagsCannotBeMergedOrExtracted() {
        source.setInventorySlotContents(0, new ItemStack(input, 6));
        target.setInventorySlotContents(0, new ItemStack(input, 0));
        target.setInventorySlotContents(1, new ItemStack(input, 3));
        target.getStackInSlot(1)
            .setTagCompound(new NBTTagCompound());
        assertEquals(0, move(source, 0, target, 0, 6));
        assertEquals(0, move(source, 0, target, 1, 6));
        assertEquals(0, move(target, 0, source, 0, 6));
        assertEquals(6, source.getStackInSlot(0).stackSize);
        assertFalse(Items.swap(Items.internal(source), 0, Items.internal(target), 0, false, NO_OVERFLOW));
        assertEquals(0, target.getStackInSlot(0).stackSize);
    }

    @Test
    public void swapHonorsBothPermissionsAndSafeMode() {
        source.setInventorySlotContents(1, new ItemStack(input, 6));
        Items.Inventory left = Items.internal(source);
        Items.Inventory right = Items.internal(target);
        assertFalse(Items.swap(left, 1, right, 2, true, NO_OVERFLOW));
        assertTrue(Items.swap(left, 1, right, 2, false, NO_OVERFLOW));
        assertNull(source.getStackInSlot(1));
        source.setInventorySlotContents(1, new ItemStack(other, 4));
        assertTrue(Items.swap(left, 1, right, 2, true, NO_OVERFLOW));
        assertSame(
            input,
            source.getStackInSlot(1)
                .getItem());
        assertSame(
            other,
            target.getStackInSlot(2)
                .getItem());
        Sided machine = new Sided();
        machine.setInventorySlotContents(2, new ItemStack(other, 3));
        assertFalse(Items.swap(left, 1, new Items.Inventory(machine, ForgeDirection.NORTH), 2, true, NO_OVERFLOW));
        assertSame(
            input,
            source.getStackInSlot(1)
                .getItem());
        assertSame(
            other,
            machine.getStackInSlot(2)
                .getItem());
    }

    @Test
    public void swapReturnsTheFirstStackIfTheSecondWriteIsRejected() {
        InventoryBasic first = new InventoryBasic("selective", false, 1) {

            @Override
            public void setInventorySlotContents(int slot, ItemStack stack) {
                if (stack == null || stack.getItem() != other) super.setInventorySlotContents(slot, stack);
            }
        };
        first.setInventorySlotContents(0, new ItemStack(input, 3));
        target.setInventorySlotContents(1, new ItemStack(other, 6));
        assertFalse(Items.swap(Items.internal(first), 0, Items.internal(target), 1, true, NO_OVERFLOW));
        assertSame(
            input,
            first.getStackInSlot(0)
                .getItem());
        assertEquals(3, first.getStackInSlot(0).stackSize);
        assertSame(
            other,
            target.getStackInSlot(1)
                .getItem());
        assertEquals(6, target.getStackInSlot(1).stackSize);
    }

    private static final class Sided extends InventoryBasic implements ISidedInventory {

        private Sided() {
            super("sided", false, 4);
        }

        @Override
        public int[] getAccessibleSlotsFromSide(int side) {
            return side == ForgeDirection.NORTH.ordinal() ? new int[] { 2, 1 } : new int[0];
        }

        @Override
        public boolean canInsertItem(int slot, ItemStack stack, int side) {
            return slot == 1 && side == ForgeDirection.NORTH.ordinal();
        }

        @Override
        public boolean canExtractItem(int slot, ItemStack stack, int side) {
            return slot == 2 && side == ForgeDirection.NORTH.ordinal();
        }
    }
}
