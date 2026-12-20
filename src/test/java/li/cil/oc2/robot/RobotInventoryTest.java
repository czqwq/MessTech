/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

public class RobotInventoryTest {

    @Test
    public void transfersOnlyWhatFitsAndSwapsWholeStacks() {
        InventoryBasic cargo = new InventoryBasic("cargo", false, 3);
        Item item = new Item();
        ItemStack first = new ItemStack(item, 7);
        ItemStack other = new ItemStack(new Item());
        cargo.setInventorySlotContents(0, first);
        cargo.setInventorySlotContents(1, new ItemStack(item, 62));
        cargo.setInventorySlotContents(2, other);
        assertTrue(RobotInventory.transfer(cargo, 0, 1, 7));
        assertEquals(5, first.stackSize);
        assertEquals(64, cargo.getStackInSlot(1).stackSize);
        assertFalse(RobotInventory.transfer(cargo, 0, 1, 1));
        assertFalse(RobotInventory.transfer(cargo, 0, 2, 4));
        assertTrue(RobotInventory.transfer(cargo, 0, 2, 5));
        assertSame(other, cargo.getStackInSlot(0));
        assertSame(first, cargo.getStackInSlot(2));
        assertThrows(IllegalArgumentException.class, () -> RobotInventory.transfer(cargo, 0, -1, 1));
    }

    @Test
    public void damagedToolsDoNotMergeOrSwapAsDifferentVariants() {
        InventoryBasic cargo = new InventoryBasic("cargo", false, 3);
        Item tool = new Item().setMaxStackSize(1);
        cargo.setInventorySlotContents(0, new ItemStack(tool, 1, 3));
        cargo.setInventorySlotContents(1, new ItemStack(tool, 1, 6));
        assertFalse(RobotInventory.transfer(cargo, 0, 1, 1));
        assertEquals(
            3,
            cargo.getStackInSlot(0)
                .getItemDamage());
        assertTrue(RobotInventory.transfer(cargo, 0, 2, 1));
        assertNull(cargo.getStackInSlot(0));
        assertEquals(
            3,
            cargo.getStackInSlot(2)
                .getItemDamage());
    }

    @Test
    public void packedSlotsRequireUniqueTypedAddresses() {
        NBTTagList slots = new NBTTagList();
        NBTTagCompound entry = new NBTTagCompound();
        entry.setShort("id", (short) 1);
        entry.setShort("Damage", (short) 0);
        entry.setByte("Count", (byte) 1);
        slots.appendTag(entry);
        assertFalse(RobotInventory.validSlots(slots, 12));
        entry.setByte("Slot", (byte) 11);
        assertTrue(RobotInventory.validSlots(slots, 12));
        slots.appendTag(entry.copy());
        assertFalse(RobotInventory.validSlots(slots, 12));
        entry.setByte("Slot", (byte) 12);
        assertFalse(RobotInventory.validSlots(slots, 12));
        NBTTagList wrong = new NBTTagList();
        wrong.appendTag(new NBTTagString("not a slot"));
        assertFalse(RobotInventory.validSlots(wrong, 12));
    }

    @Test
    public void emptyTanksCannotHideFluidOrOverflow() {
        NBTTagCompound tag = new NBTTagCompound();
        assertTrue(RobotInventory.validTank(tag, 12000));
        tag.setString("Tank", "not a tank");
        assertFalse(RobotInventory.validTank(tag, 12000));
        NBTTagCompound tank = new NBTTagCompound();
        tag.setTag("Tank", tank);
        tank.setString("Empty", "");
        assertTrue(RobotInventory.validTank(tag, 12000));
        tank.setInteger("Amount", 500);
        assertFalse(RobotInventory.validTank(tag, 12000));
        tank.removeTag("Empty");
        assertFalse(RobotInventory.validTank(tag, 12000));
        tank.setString("FluidName", "water");
        tank.setInteger("Amount", 12001);
        assertFalse(RobotInventory.validTank(tag, 12000));
    }
}
