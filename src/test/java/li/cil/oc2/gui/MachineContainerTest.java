/* SPDX-License-Identifier: MIT */

package li.cil.oc2.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MachineContainerTest {

    @Test
    public void shiftClickFillsOpenSocketsThenCargoWithoutChangingEquippedTool() {
        Item item = new Item();
        List<Slot> slots = slots(12 + 12 + 36 + 1);
        ItemStack installed = new ItemStack(item);
        slots.get(0)
            .putStack(installed);
        ItemStack tool = new ItemStack(item, 3);
        slots.get(60)
            .putStack(tool);
        slots.get(14)
            .putStack(new ItemStack(item, 61));
        ItemStack stack = new ItemStack(item, 20);
        MachineContainer.insertFromPlayer(stack, slots, 12, 24);
        assertSame(
            installed,
            slots.get(0)
                .getStack());
        for (int i = 0; i < 12; i++) assertEquals(
            1,
            slots.get(i)
                .getStack().stackSize);
        assertEquals(
            64,
            slots.get(14)
                .getStack().stackSize);
        assertEquals(
            6,
            slots.get(12)
                .getStack().stackSize);
        assertSame(
            tool,
            slots.get(60)
                .getStack());
        assertEquals(3, tool.stackSize);
        assertEquals(0, stack.stackSize);
    }

    @Test
    public void fullCargoDoesNotFallThroughToEquipmentOrPlayersOwnSlots() {
        Item item = new Item();
        List<Slot> slots = slots(61);
        for (int i = 0; i < 24; i++) slots.get(i)
            .putStack(new ItemStack(item, i < 12 ? 1 : 64));
        ItemStack stack = new ItemStack(item, 4);
        MachineContainer.insertFromPlayer(stack, slots, 12, 24);
        assertEquals(4, stack.stackSize);
        for (int i = 24; i < slots.size(); i++) assertNull(
            slots.get(i)
                .getStack());
    }

    @Test
    public void invalidSocketsDistinctNbtAndSlotLimitsAreRespected() {
        Item item = new Item();
        List<Slot> slots = slots(5);
        slots.set(0, new Slot(slots.get(0).inventory, 0, 0, 0) {

            @Override
            public boolean isItemValid(ItemStack stack) {
                return false;
            }
        });
        ItemStack tagged = new ItemStack(item, 4);
        tagged.setTagCompound(new NBTTagCompound());
        tagged.getTagCompound()
            .setString("data", "device");
        slots.get(1)
            .putStack(tagged);
        slots.set(2, new Slot(slots.get(2).inventory, 2, 0, 0) {

            @Override
            public int getSlotStackLimit() {
                return 3;
            }
        });
        ItemStack stack = new ItemStack(item, 5);
        MachineContainer.insertFromPlayer(stack, slots, 1, 3);
        assertNull(
            slots.get(0)
                .getStack());
        assertSame(
            tagged,
            slots.get(1)
                .getStack());
        assertEquals(4, tagged.stackSize);
        assertEquals(
            3,
            slots.get(2)
                .getStack().stackSize);
        assertEquals(2, stack.stackSize);
    }

    private static List<Slot> slots(int count) {
        InventoryBasic inventory = new InventoryBasic("test", false, count);
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < count; i++) slots.add(new Slot(inventory, i, 0, 0));
        return slots;
    }
}
