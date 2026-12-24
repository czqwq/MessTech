/* SPDX-License-Identifier: MIT */
package li.cil.oc2.recipe;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import li.cil.oc2.media.MediaImages;
import li.cil.oc2.storage.MediaState;

/**
 * Two-item OC2 tool recipes. The wrench and CPU return themselves via Forge's item container hooks.
 * The wrench selects reset or erasure here, so the two recipes cannot shadow one another in 1.7.
 */
public final class MediaRecipe extends ShapelessOreRecipe {

    private final Item medium;
    private final Item tool;
    private final String image;

    MediaRecipe(ItemStack output, Item tool, String image) {
        super(output, output.getItem(), tool);
        this.medium = output.getItem();
        this.tool = tool;
        this.image = image;
    }

    @Override
    public boolean matches(InventoryCrafting matrix, World world) {
        ItemStack input = source(matrix);
        if (input == null) return false;
        return allowed(input, world != null && world.isRemote);
    }

    boolean canWrite(boolean remote) {
        if (remote && "hdd/sedna".equals(image)) return Recipes.clientLinuxAvailable();
        MediaImages.Descriptor descriptor = remote ? MediaImages.describe(image) : MediaImages.describeLocal(image);
        return descriptor != null && image.startsWith(descriptor.medium + "/");
    }

    private boolean allowed(ItemStack input, boolean remote) {
        return image.isEmpty() || (!MediaState.needsRepair(input) && canWrite(remote));
    }

    boolean staleResult(InventoryCrafting matrix, ItemStack result) {
        // Wrench recipes and a different recipe's occupied output are independent of this writer.
        if (image.isEmpty() || result != null && !ItemStack.areItemStacksEqual(getRecipeOutput(), result)) return false;
        ItemStack input = source(matrix);
        return input != null && !MediaState.needsRepair(input) && canWrite(false) != (result != null);
    }

    /** Same result as the table for this specific disk, without a world, inventory or commit event. */
    public ItemStack preview(ItemStack input) {
        if (input == null || input.getItem() != medium || !valid(input) || !allowed(input, true)) return null;
        return transform(input);
    }

    @Override
    public ItemStack getCraftingResult(InventoryCrafting matrix) {
        ItemStack input = source(matrix);
        return input == null ? null : transform(input);
    }

    ItemStack replacedMedium(IInventory matrix, ItemStack result) {
        if (!getRecipeOutput().isItemEqual(result)) return null;
        ItemStack input = source(matrix);
        if (input == null || MediaState.inconsistent(input)) return null;
        // Shift-click can reduce result.stackSize to zero before ItemCraftedEvent is fired.
        ItemStack expected = transform(input);
        return expected != null && ItemStack.areItemStackTagsEqual(result, expected) ? input : null;
    }

    private ItemStack transform(ItemStack input) {
        if (MediaState.needsRepair(input)) {
            return image.isEmpty() ? MediaState.reset(input) : null;
        }
        // A fresh stack prevents carrying a volume's UUID, capacity or old image into the new medium.
        return getRecipeOutput().copy();
    }

    private ItemStack source(IInventory matrix) {
        ItemStack input = null;
        boolean foundTool = false;
        for (int i = 0; i < matrix.getSizeInventory(); i++) {
            ItemStack stack = matrix.getStackInSlot(i);
            if (stack == null) continue;
            if (stack.getItem() == medium && input == null) {
                input = stack;
            } else if (stack.getItem() == tool && !foundTool) {
                foundTool = true;
            } else {
                return null;
            }
            if (!valid(stack)) return null;
        }
        return foundTool ? input : null;
    }

    private static boolean valid(ItemStack stack) {
        // Every medium and tool is unstackable. Retiring one of several copies would invalidate the others.
        return stack.stackSize == 1 && stack.getItemDamage() == 0;
    }
}
