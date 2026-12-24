/* SPDX-License-Identifier: MIT */

package li.cil.oc2.item;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

import org.junit.Test;

public class DeviceBlockItemTest {

    @Test
    public void inspectHardwareBeforeLoadingAnyItem() {
        NBTTagCompound tag = new NBTTagCompound();
        assertTrue(DeviceBlockItem.validStructure(tag));
        tag.setInteger("Energy", -1);
        assertFalse(DeviceBlockItem.validStructure(tag));
        tag.setInteger("Energy", 2000);
        tag.setString("Hardware", "not a list");
        assertFalse(DeviceBlockItem.validStructure(tag));
        NBTTagList wrong = new NBTTagList();
        wrong.appendTag(new NBTTagString("slot"));
        tag.setTag("Hardware", wrong);
        assertFalse(DeviceBlockItem.validStructure(tag));
        NBTTagList slots = new NBTTagList();
        tag.setTag("Hardware", slots);
        for (int i = 0; i < 14; i++) slots.appendTag(part(i));
        assertTrue(DeviceBlockItem.validStructure(tag));
        slots.appendTag(part(14));
        assertFalse(DeviceBlockItem.validStructure(tag));
    }

    @Test
    public void requiresUniqueSlotsAndTypedSingleItems() {
        NBTTagCompound tag = new NBTTagCompound();
        NBTTagList slots = new NBTTagList();
        NBTTagCompound item = part(8);
        slots.appendTag(item);
        tag.setTag("Hardware", slots);
        assertTrue(DeviceBlockItem.validStructure(tag));
        item.setInteger("Slot", 8);
        assertFalse(DeviceBlockItem.validStructure(tag));
        item.setByte("Slot", (byte) -1);
        assertFalse(DeviceBlockItem.validStructure(tag));
        item.setByte("Slot", (byte) 14);
        assertFalse(DeviceBlockItem.validStructure(tag));
        item.setByte("Slot", (byte) 13);
        item.setByte("Count", (byte) 2);
        assertFalse(DeviceBlockItem.validStructure(tag));
        item.setByte("Count", (byte) 1);
        item.setString("tag", "invalid");
        assertFalse(DeviceBlockItem.validStructure(tag));
        item.setTag("tag", new NBTTagCompound());
        assertTrue(DeviceBlockItem.validStructure(tag));
        slots.appendTag(part(13));
        assertFalse(DeviceBlockItem.validStructure(tag));
    }

    private static NBTTagCompound part(int slot) {
        NBTTagCompound item = new NBTTagCompound();
        item.setShort("id", (short) 11);
        item.setShort("Damage", (short) 2);
        item.setByte("Count", (byte) 1);
        item.setByte("Slot", (byte) slot);
        return item;
    }
}
