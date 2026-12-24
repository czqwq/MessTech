package li.cil.oc2.recipe;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import li.cil.oc2.Config;
import li.cil.oc2.media.MediaImages;

public class MediaRecipeTest {

    @Rule
    public final TemporaryFolder media = new TemporaryFolder();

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
    public void catalogChangesRefreshOnlyTheAffectedWriterInBothVanillaGrids() throws IOException {
        File empty = media.newFolder();
        File withLinux = media.newFolder();
        Path pack = withLinux.toPath()
            .resolve("oc2/data/oc2/block_devices/hdd");
        Files.createDirectories(pack);
        Files.write(pack.resolve("sedna.json"), new byte[] { '{', '}' });
        Files.write(pack.resolve("sedna.bin"), new byte[] { 42 });
        ItemStack image = medium.copy();
        image.setTagCompound(new NBTTagCompound());
        image.getTagCompound()
            .setString("oc2Image", "hdd/sedna");
        MediaRecipe linux = new MediaRecipe(image, tool.getItem(), "hdd/sedna");
        medium.setTagCompound(new NBTTagCompound());
        medium.getTagCompound()
            .setString("oc2:blob", "live");
        ItemStack original = medium.copy();
        boolean previous = Recipes.clientLinuxAvailable();
        int previousLimit = Config.maxBlobCapacity;
        try {
            for (int width : new int[] { 2, 3 }) {
                InventoryCrafting matrix = matrix(width);
                matrix.setInventorySlotContents(0, medium);
                matrix.setInventorySlotContents(width * width - 1, tool);
                // A tiny custom template still fits where the bundled 8 MiB Linux disk does not.
                Config.maxBlobCapacity = 4 << 20;
                MediaImages.initialize(withLinux);
                Recipes.setClientLinuxAvailable(false);
                assertFalse(linux.canWrite(true));
                assertNull(linux.preview(medium));
                assertTrue(linux.matches(matrix, null));
                assertTrue(linux.staleResult(matrix, null));
                Recipes.setClientLinuxAvailable(true);
                assertTrue(linux.canWrite(true));
                assertTrue(ItemStack.areItemStacksEqual(image, linux.preview(medium)));
                ItemStack cached = linux.getCraftingResult(matrix);
                assertFalse(linux.staleResult(matrix, cached));
                assertNull(linux.replacedMedium(matrix, medium));
                assertSame(medium, linux.replacedMedium(matrix, image));
                MediaImages.initialize(empty);
                // A stale true flag cannot revive a disk removed by the current catalog.
                assertFalse(linux.canWrite(true));
                assertFalse(linux.matches(matrix, null));
                assertTrue(linux.staleResult(matrix, cached));
                assertFalse(linux.staleResult(matrix, null));
                assertFalse(linux.staleResult(matrix, original));
                assertFalse(erase.staleResult(matrix, cached));
                matrix.setInventorySlotContents(1, tool.copy());
                assertFalse(linux.staleResult(matrix, cached));
                assertTrue(ItemStack.areItemStacksEqual(original, medium));
            }
        } finally {
            Config.maxBlobCapacity = previousLimit;
            MediaImages.initialize(empty);
            Recipes.setClientLinuxAvailable(previous);
        }
    }

    @Test
    public void repairAndConfirmationPreviewsPreserveCapacityAndNeverMutateTheDisk() {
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
            Recipes.setClientLinuxAvailable(true);
            for (byte status : new byte[] { 1, 2 }) {
                medium.setStackDisplayName("archive");
                NBTTagCompound tag = medium.getTagCompound();
                tag.setString("oc2Image", "hdd/openos2");
                tag.setInteger("oc2Capacity", 32768);
                tag.setString("oc2:blob", "disk");
                tag.setLong("oc2:revision", 11);
                tag.setLong("oc2:previous", 10);
                tag.setByte("oc2:mediaState", status);
                ItemStack original = medium.copy();
                assertNull(linux.preview(medium));
                assertTrue(erase.matches(matrix, null));
                ItemStack preview = erase.preview(medium);
                assertTrue(ItemStack.areItemStacksEqual(preview, erase.getCraftingResult(matrix)));
                NBTTagCompound output = preview.getTagCompound();
                assertEquals("hdd/openos2", output.getString("oc2Image"));
                assertEquals(32768, output.getInteger("oc2Capacity"));
                assertEquals(
                    "archive",
                    output.getCompoundTag("display")
                        .getString("Name"));
                if (status == 1) {
                    assertFalse(output.hasKey("oc2:mediaState"));
                    assertFalse(output.hasKey("oc2:blob"));
                    assertFalse(output.hasKey("oc2:revision"));
                    assertFalse(output.hasKey("oc2:previous"));
                    assertSame(medium, erase.replacedMedium(matrix, preview));
                } else {
                    assertEquals(3, output.getByte("oc2:mediaState"));
                    assertEquals("disk", output.getString("oc2:blob"));
                    assertEquals(11, output.getLong("oc2:revision"));
                    assertEquals(10, output.getLong("oc2:previous"));
                    assertNull(erase.replacedMedium(matrix, preview));
                }
                assertTrue(ItemStack.areItemStacksEqual(original, medium));
            }
        } finally {
            Recipes.setClientLinuxAvailable(previous);
        }
    }

    @Test
    public void rejectStackedToolsOrVolumesBeforeRetiringAnything() {
        InventoryCrafting matrix = matrix(2);
        matrix.setInventorySlotContents(0, medium);
        matrix.setInventorySlotContents(3, tool);
        ItemStack output = erase.getCraftingResult(matrix);
        for (ItemStack stack : new ItemStack[] { medium, tool }) {
            stack.stackSize = 2;
            assertFalse(erase.matches(matrix, null));
            assertNull(erase.getCraftingResult(matrix));
            assertNull(erase.replacedMedium(matrix, output));
            if (stack == medium) assertNull(erase.preview(medium));
            stack.stackSize = 1;
            stack.setItemDamage(1);
            assertFalse(erase.matches(matrix, null));
            stack.setItemDamage(0);
        }
        assertTrue(erase.matches(matrix, null));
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
