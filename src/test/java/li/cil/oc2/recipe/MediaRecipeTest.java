package li.cil.oc2.recipe;

import static org.junit.Assert.*;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc2.media.MediaImages;

public class MediaRecipeTest {

    private final ItemStack medium = new ItemStack(new Item());
    private final ItemStack tool = new ItemStack(new Item());
    private final MediaRecipe erase = new MediaRecipe(medium, tool.getItem(), "");

    @Test
    public void erasingDoesNotMutateTheInputOrCarryOverItsData() {
        InventoryCrafting matrix = matrix(2);
        medium.setTagCompound(new NBTTagCompound());
        medium.getTagCompound()
            .setString("oc2:blob", "old");
        medium.getTagCompound()
            .setInteger("oc2Capacity", 32768);
        medium.getTagCompound()
            .setString("oc2Image", "hdd/openos2");
        tool.setStackDisplayName("my wrench");
        ItemStack originalTool = tool.copy();
        matrix.setInventorySlotContents(1, tool);
        matrix.setInventorySlotContents(2, medium);
        assertTrue(erase.matches(matrix, null));
        ItemStack result = erase.getCraftingResult(matrix);
        assertEquals(1, result.stackSize);
        assertSame(medium.getItem(), result.getItem());
        assertFalse(result.hasTagCompound());
        assertEquals(
            "old",
            medium.getTagCompound()
                .getString("oc2:blob"));
        assertTrue(ItemStack.areItemStacksEqual(originalTool, tool));
        assertNotSame(result, erase.getCraftingResult(matrix));
        result.stackSize = 0;
        assertSame(medium, erase.replacedMedium(matrix, result));
        assertNull(erase.replacedMedium(matrix, medium));
        assertNull(erase.replacedMedium(matrix, tool));
    }

    @Test
    public void requiresExactlyOneOccupiedSlotOfEachKind() {
        InventoryCrafting matrix = matrix(3);
        matrix.setInventorySlotContents(8, medium);
        assertFalse(erase.matches(matrix, null));
        matrix.setInventorySlotContents(0, tool);
        assertTrue(erase.matches(matrix, null));
        for (ItemStack extra : new ItemStack[] { tool.copy(), medium.copy(), new ItemStack(new Item()) }) {
            matrix.setInventorySlotContents(4, extra);
            assertFalse(erase.matches(matrix, null));
            assertNull(erase.getCraftingResult(matrix));
            assertNull(erase.replacedMedium(matrix, medium));
        }
        matrix.setInventorySlotContents(4, null);
        medium.stackSize = 0;
        assertFalse(erase.matches(matrix, null));
    }

    @Test
    public void clientUsesTheServersLinuxFlagWithoutChangingServerAvailability() {
        ItemStack image = medium.copy();
        image.setTagCompound(new NBTTagCompound());
        image.getTagCompound()
            .setString("oc2Image", "hdd/sedna");
        MediaRecipe linux = new MediaRecipe(image, tool.getItem(), "hdd/sedna");
        InventoryCrafting matrix = matrix(2);
        matrix.setInventorySlotContents(0, medium);
        matrix.setInventorySlotContents(3, tool);
        boolean previous = Recipes.clientLinuxAvailable();
        try {
            Recipes.setClientLinuxAvailable(false);
            assertFalse(linux.canWrite(true));
            Recipes.setClientLinuxAvailable(true);
            assertTrue(linux.canWrite(true));
            assertEquals(MediaImages.available("hdd/sedna"), linux.matches(matrix, null));
            assertNull(linux.replacedMedium(matrix, medium));
            assertSame(medium, linux.replacedMedium(matrix, image));
        } finally {
            Recipes.setClientLinuxAvailable(previous);
        }
    }

    private static InventoryCrafting matrix(int width) {
        return new InventoryCrafting(new Container() {

            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return true;
            }
        }, width, width);
    }
}
