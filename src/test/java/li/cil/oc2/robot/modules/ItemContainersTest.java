/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class ItemContainersTest {

    private final Item component = new Item();
    private final Item box = new Item().setMaxStackSize(1);
    private final InventoryBasic cargo = new InventoryBasic("cargo", false, 5);

    private ItemStack load(int count) {
        ItemStack stack = new ItemStack(box);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("count", count);
        stack.setTagCompound(tag);
        cargo.setInventorySlotContents(2, stack);
        return stack;
    }

    private int stored() {
        return cargo.getStackInSlot(2)
            .getTagCompound()
            .getInteger("count");
    }

    private InventoryBasic open(ItemStack stack) {
        return open(stack, 64, true);
    }

    private InventoryBasic open(ItemStack stack, int limit, boolean persist) {
        NBTTagCompound tag = stack.getTagCompound();
        int count = tag.getInteger("count");
        InventoryBasic result = new InventoryBasic("server", false, 1) {

            @Override
            public boolean isItemValidForSlot(int slot, ItemStack item) {
                return item != null && item.getItem() == component;
            }

            @Override
            public int getInventoryStackLimit() {
                return limit;
            }

            @Override
            public void markDirty() {
                ItemStack current = getStackInSlot(0);
                if (persist) tag.setInteger("count", current == null ? 0 : current.stackSize);
                else tag.setInteger("unrelated", tag.getInteger("unrelated") + 1);
            }
        };
        if (count > 0) result.setInventorySlotContents(0, new ItemStack(component, count));
        return result;
    }

    @Test
    public void nativeMovesCommitOnlyTheStagedContainerAndCargo() {
        ItemStack original = load(3);
        ItemStack source = new ItemStack(component, 7);
        cargo.setInventorySlotContents(0, source);
        assertEquals(5, ItemContainers.transfer(cargo, 2, 0, -1, 5, true, 2, this::open));
        assertEquals(8, stored());
        assertEquals(2, cargo.getStackInSlot(0).stackSize);
        assertEquals(7, source.stackSize);
        assertEquals(
            3,
            original.getTagCompound()
                .getInteger("count"));
        assertEquals(8, ItemContainers.transfer(cargo, 2, 4, -1, 64, false, 2, this::open));
        assertEquals(0, stored());
        assertEquals(8, cargo.getStackInSlot(4).stackSize);
        assertEquals(0, ItemContainers.transfer(cargo, 2, 2, -1, 1, true, 2, this::open));
    }

    @Test
    public void ocDropFindsTheFirstAcceptedStackAndHonorsTheContainerLimit() {
        load(0);
        ItemStack incompatible = new ItemStack(new Item());
        cargo.setInventorySlotContents(0, incompatible);
        cargo.setInventorySlotContents(1, new ItemStack(component, 4));
        cargo.setInventorySlotContents(4, new ItemStack(component, 5));
        assertEquals(1, ItemContainers.transfer(cargo, 2, -1, 0, 64, true, 4, stack -> open(stack, 1, true)));
        assertEquals(1, stored());
        assertSame(incompatible, cargo.getStackInSlot(0));
        assertEquals(3, cargo.getStackInSlot(1).stackSize);
        assertEquals(5, cargo.getStackInSlot(4).stackSize);
    }

    @Test
    public void ocSuckFillsTheSelectedSlotThenMergesBeforeUsingAnEmptySlot() {
        load(12);
        cargo.setInventorySlotContents(4, new ItemStack(component, 63));
        cargo.setInventorySlotContents(1, new ItemStack(component, 60));
        assertEquals(8, ItemContainers.transfer(cargo, 2, -1, 0, 8, false, 4, this::open));
        assertEquals(64, cargo.getStackInSlot(4).stackSize);
        assertEquals(64, cargo.getStackInSlot(1).stackSize);
        assertEquals(3, cargo.getStackInSlot(0).stackSize);
        assertNull(cargo.getStackInSlot(3));
        assertEquals(4, stored());
        assertEquals(2, ItemContainers.transfer(cargo, 2, -1, 0, 2, false, 3, this::open));
        assertEquals(2, cargo.getStackInSlot(3).stackSize);
        assertEquals(2, stored());
    }

    @Test
    public void containerItselfIsExcludedEvenIfSelectedAndNoOtherSpaceIsAvailable() {
        ItemStack original = load(7);
        for (int i = 0; i < cargo.getSizeInventory(); i++) {
            if (i != 2) cargo.setInventorySlotContents(i, new ItemStack(component, 64));
        }
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 64, false, 2, this::open));
        assertSame(original, cargo.getStackInSlot(2));
        assertEquals(7, stored());
    }

    @Test
    public void ghostStacksAndProvidersThatOnlyWriteMetadataCannotProduceItems() {
        ItemStack original = load(5);
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 5, false, 1, stack -> open(stack, 0, true)));
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 5, false, 1, stack -> open(stack, 64, false)));
        assertNull(cargo.getStackInSlot(1));
        assertSame(original, cargo.getStackInSlot(2));
        assertEquals(5, stored());
        cargo.setInventorySlotContents(0, new ItemStack(component, 3));
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 3, true, 1, stack -> open(stack, 64, false)));
        assertEquals(3, cargo.getStackInSlot(0).stackSize);
    }

    @Test
    public void liveCargoChangesCancelTheEntireMove() {
        ItemStack original = load(3);
        ItemStack other = new ItemStack(new Item());
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 2, false, 1, stack -> {
            cargo.setInventorySlotContents(4, other);
            return open(stack);
        }));
        assertSame(other, cargo.getStackInSlot(4));
        assertSame(original, cargo.getStackInSlot(2));
        assertNull(cargo.getStackInSlot(1));
        assertThrows(
            IllegalArgumentException.class,
            () -> ItemContainers.transfer(cargo, 2, -1, 1, 2, false, 1, this::open));
        assertThrows(
            IllegalArgumentException.class,
            () -> ItemContainers.transfer(cargo, 2, 0, -1, 2, false, 1, stack -> cargo));
    }

    @Test
    public void sharedInventoryProviderIsRejectedBeforeMutation() {
        ItemStack original = load(4);
        InventoryBasic shared = open(original);
        assertEquals(0, ItemContainers.transfer(cargo, 2, -1, 0, 3, false, 1, stack -> shared));
        assertEquals(4, shared.getStackInSlot(0).stackSize);
        assertEquals(4, stored());
        assertNull(cargo.getStackInSlot(1));
    }
}
