/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.nei;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

/** Deliberately usable with no NEI or client classes on the test class path. */
public class RecipeSubtypeTest {

    @Test
    public void mediaImagesAreDistinctButVolumeIdentityIsPrivate() {
        NBTTagCompound first = image("flash/riscv");
        NBTTagCompound second = image("flash/riscv");
        first.setString("oc2:blob", "disk");
        first.setLong("oc2:revision", 2);
        first.setLong("oc2:previous", 1);
        first.setByte("oc2:mediaState", (byte) 2);
        first.setInteger("oc2Capacity", 32768);
        assertTrue(RecipeSubtype.same("flash_memory", first, second));
        assertFalse(RecipeSubtype.same("flash_memory", first, image("flash/z80")));
        assertFalse(RecipeSubtype.same("flash_memory", first, null));
        assertFalse(RecipeSubtype.same("floppy", image("pack:test"), image("pack:other")));
        assertTrue(RecipeSubtype.same("hard_drive_small", null, new NBTTagCompound()));
        ItemStack disk = new ItemStack(new Item());
        disk.setTagCompound(first);
        ItemStack original = disk.copy();
        NBTTagCompound display = RecipeSubtype.displayMedium(disk)
            .getTagCompound();
        assertFalse(display.hasKey("oc2:blob"));
        assertFalse(display.hasKey("oc2:revision"));
        assertFalse(display.hasKey("oc2:previous"));
        assertEquals(2, display.getByte("oc2:mediaState"));
        assertEquals(32768, display.getInteger("oc2Capacity"));
        assertEquals("flash/riscv", display.getString("oc2Image"));
        assertTrue(ItemStack.areItemStacksEqual(original, disk));
    }

    @Test
    public void compareInstalledHardwareBySlotAndImageWithoutChargeOrCargo() {
        NBTTagCompound cpu = part(0, 10, "");
        NBTTagCompound flash = part(9, 11, "flash/riscv");
        NBTTagCompound first = hardware(cpu, flash);
        NBTTagCompound second = hardware(flash, cpu);
        first.setInteger("Energy", 123);
        second.setBoolean("Preconfigured", true);
        assertTrue(RecipeSubtype.same("computer", first, second));
        assertFalse(RecipeSubtype.same("computer", first, null));
        assertFalse(RecipeSubtype.same("computer", first, hardware(cpu, part(9, 11, "flash/z80"))));
        assertFalse(RecipeSubtype.same("computer", first, hardware(cpu, part(8, 11, "flash/riscv"))));
        assertFalse(RecipeSubtype.same("computer", first, hardware(part(0, 12, ""), flash)));
        first.setTag("Cargo", new NBTTagList());
        assertTrue(RecipeSubtype.same("robot", robot(first), robot(second)));
        assertFalse(RecipeSubtype.same("robot", robot(first), null));
        assertTrue(RecipeSubtype.same("robot", robot(new NBTTagCompound()), null));
    }

    @Test
    public void malformedHardwareCannotMatchAnEmptyOrPreinstalledExample() {
        NBTTagCompound cpu = part(0, 1, "");
        assertFalse(RecipeSubtype.same("computer", hardware(cpu, cpu), hardware(cpu)));
        assertFalse(RecipeSubtype.same("computer", hardware(part(14, 1, "")), null));
        assertFalse(RecipeSubtype.same("robot", robot(hardware(part(12, 1, ""))), null));
        NBTTagCompound invalid = new NBTTagCompound();
        invalid.setString("Hardware", "oops");
        assertFalse(RecipeSubtype.same("computer", invalid, null));
        invalid.setString("Robot", "oops");
        assertFalse(RecipeSubtype.same("robot", invalid, null));
        cpu.setByte("Count", (byte) 2);
        assertFalse(RecipeSubtype.same("computer", hardware(cpu), hardware(part(0, 1, ""))));
    }

    @Test
    public void missingMediaCannotAppearInAnInstallationExample() {
        NBTTagList slots = hardware(part(0, 10, "")).getTagList("Hardware", 10);
        assertTrue(RecipeSubtype.installedImagesAvailable(slots));
        slots.appendTag(part(5, 11, "removed:block_devices/hdd/depot.bin"));
        assertFalse(RecipeSubtype.installedImagesAvailable(slots));
    }

    private static NBTTagCompound image(String name) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("oc2Image", name);
        return tag;
    }

    private static NBTTagCompound robot(NBTTagCompound data) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("Robot", data);
        return tag;
    }

    private static NBTTagCompound hardware(NBTTagCompound... parts) {
        NBTTagList slots = new NBTTagList();
        for (NBTTagCompound part : parts) slots.appendTag(part);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("Hardware", slots);
        return tag;
    }

    private static NBTTagCompound part(int slot, int id, String image) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByte("Slot", (byte) slot);
        tag.setByte("Count", (byte) 1);
        tag.setShort("id", (short) id);
        tag.setShort("Damage", (short) 0);
        if (!image.isEmpty()) tag.setTag("tag", image(image));
        return tag;
    }
}
