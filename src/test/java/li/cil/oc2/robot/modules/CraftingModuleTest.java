/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import static org.junit.Assert.*;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class CraftingModuleTest {

    private final InventoryBasic cargo = new InventoryBasic("cargo", false, 10);
    private final ItemStack disk = new ItemStack(new Item().setMaxStackSize(1));
    private final ItemStack tool = new ItemStack(new Item().setMaxStackSize(1));
    private final ItemStack result = new ItemStack(disk.getItem());

    private Cargo plan() {
        disk.setTagCompound(new NBTTagCompound());
        disk.getTagCompound()
            .setString("oc2:blob", "original");
        cargo.setInventorySlotContents(2, disk);
        cargo.setInventorySlotContents(8, tool);
        Cargo plan = new Cargo(cargo);
        plan.set(2, null);
        return plan;
    }

    @Test
    public void cancelledOrOversizedOutputCannotConsumeTheDisk() {
        for (int count : new int[] { 0, 2 }) {
            Cargo plan = plan();
            result.stackSize = count;
            assertFalse(CraftingModule.commitResult(plan, result, 9, 10));
            assertSame(disk, cargo.getStackInSlot(2));
            assertSame(tool, cargo.getStackInSlot(8));
            assertNull(cargo.getStackInSlot(9));
        }
    }

    @Test
    public void listenerChangingLiveCargoInvalidatesTheCommit() {
        Cargo plan = plan();
        ItemStack foreign = new ItemStack(new Item());
        cargo.setInventorySlotContents(9, foreign);
        assertFalse(CraftingModule.commitResult(plan, result, 9, 10));
        assertSame(disk, cargo.getStackInSlot(2));
        assertSame(foreign, cargo.getStackInSlot(9));
    }

    @Test
    public void committedInputsRetainTheOriginalDiskDespiteEditsToTheEventGrid() {
        Cargo plan = plan();
        IInventory eventGrid = CraftingModule.copyGrid(cargo);
        IInventory consumed = CraftingModule.copyGrid(cargo);
        eventGrid.getStackInSlot(2)
            .getTagCompound()
            .setString("oc2:blob", "unrelated");
        eventGrid.setInventorySlotContents(8, null);
        assertTrue(CraftingModule.commitResult(plan, result, 9, 10));
        assertNull(cargo.getStackInSlot(2));
        assertTrue(ItemStack.areItemStacksEqual(result, cargo.getStackInSlot(9)));
        assertEquals(9, consumed.getSizeInventory());
        assertEquals(
            "original",
            consumed.getStackInSlot(2)
                .getTagCompound()
                .getString("oc2:blob"));
        assertNotSame(disk, consumed.getStackInSlot(2));
        assertTrue(ItemStack.areItemStacksEqual(tool, consumed.getStackInSlot(8)));
    }
}
