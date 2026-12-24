/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.nei;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.StatCollector;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import codechicken.nei.PositionedStack;
import codechicken.nei.api.IOverlayHandler;
import codechicken.nei.api.IRecipeOverlayRenderer;
import codechicken.nei.recipe.IRecipeHandler;
import codechicken.nei.recipe.ShapedRecipeHandler;
import codechicken.nei.recipe.ShapelessRecipeHandler;
import li.cil.oc2.Content;
import li.cil.oc2.recipe.MediaRecipe;
import li.cil.oc2.recipe.Recipes;
import li.cil.oc2.storage.MediaState;

/** Workbench recipes where NEI's normal item/damage lookup would confuse different media or assembled machines. */
public final class VariantRecipeHandler extends ShapelessRecipeHandler {

    @Override
    public String getRecipeName() {
        return StatCollector.translateToLocal("oc2.nei.crafting");
    }

    @Override
    public Class<? extends GuiContainer> getGuiClass() {
        // The stock handler already owns the vanilla workbench arrow.
        return null;
    }

    @Override
    public void loadCraftingRecipes(String outputId, Object... results) {
        switch (outputId) {
            case "all", "crafting" -> load(null, null, false);
            case "crafting2x2" -> load(null, null, true);
            default -> super.loadCraftingRecipes(outputId, results);
        }
    }

    @Override
    public void loadCraftingRecipes(ItemStack result) {
        if (!Content.id(result)
            .isEmpty()) load(result, null, false);
    }

    @Override
    public void loadUsageRecipes(ItemStack ingredient) {
        load(null, ingredient, false);
    }

    private void load(ItemStack result, ItemStack ingredient, boolean small) {
        for (IRecipe recipe : Recipes.variantRecipes()) {
            if (small && recipe.getRecipeSize() > 4) continue;
            if (result != null && !RecipeSubtype.same(result, recipe.getRecipeOutput())) continue;
            CachedRecipe page;
            if (recipe instanceof MediaRecipe media) {
                page = mediaPage(media, ingredient);
            } else if (recipe instanceof ShapedOreRecipe shaped) {
                CachedShapedRecipe grid = forgeShapedRecipe(shaped);
                if (grid == null || ingredient != null && !grid.contains(grid.ingredients, ingredient.getItem())) {
                    continue;
                }
                grid.computeVisuals();
                page = grid;
            } else if (recipe instanceof ShapelessOreRecipe shapeless) {
                page = forgeShapelessRecipe(shapeless);
            } else {
                continue;
            }
            if (page == null) continue;
            if (ingredient != null) {
                if (!page.contains(page.getIngredients(), ingredient)) continue;
                // NEI's default permutation helper copies the query NBT. Never copy a mounted volume into NEI.
                if (!(page instanceof MediaPage)) page.setIngredientPermutation(page.getIngredients(), ingredient);
            }
            // Respect packs removing individual OC2 recipes through the Forge crafting list.
            if (!CraftingManager.getInstance()
                .getRecipeList()
                .contains(recipe)) continue;
            for (PositionedStack slot : page.getIngredients()) {
                if (Content.craftingTool(Content.id(slot.item))) {
                    slot.setTooltip(Collections.singletonList(StatCollector.translateToLocal("oc2.nei.tool")));
                }
            }
            arecipes.add(page);
        }
    }

    private MediaPage mediaPage(MediaRecipe recipe, ItemStack ingredient) {
        ItemStack input = (ItemStack) recipe.getInput()
            .get(0);
        ItemStack tool = (ItemStack) recipe.getInput()
            .get(1);
        if (ingredient != null) {
            if (ingredient.isItemEqual(input)) input = RecipeSubtype.displayMedium(ingredient);
            else if (!ingredient.isItemEqual(tool)) return null;
        }
        ItemStack output = recipe.preview(input);
        if (output == null) return null;
        String hint = MediaState.inconsistent(input) ? "confirm"
            : MediaState.corrupted(input) ? "repair"
                : Content.image(output)
                    .isEmpty() ? "erase" : "write";
        MediaPage page = new MediaPage(input, tool, output);
        List<String> tooltip = Collections.singletonList(StatCollector.translateToLocal("oc2.nei." + hint));
        page.ingredients.get(0)
            .setTooltip(tooltip);
        page.result.setTooltip(tooltip);
        return page;
    }

    private final class MediaPage extends CachedShapelessRecipe {

        private MediaPage(ItemStack input, ItemStack tool, ItemStack output) {
            super(Arrays.asList(input, tool), output);
        }
    }

    // Stock auto-fill can substitute a nonempty volume for a fresh blank of the same item. Require explicit
    // disk selection for destructive operations and leave normal shaped and manual recipes transferable.
    @Override
    public boolean hasOverlay(GuiContainer gui, Container container, int recipe) {
        return !(arecipes.get(recipe) instanceof MediaPage) && super.hasOverlay(gui, container, recipe);
    }

    @Override
    public IOverlayHandler getOverlayHandler(GuiContainer gui, int recipe) {
        return arecipes.get(recipe) instanceof MediaPage ? null : super.getOverlayHandler(gui, recipe);
    }

    @Override
    public IRecipeOverlayRenderer getOverlayRenderer(GuiContainer gui, int recipe) {
        return arecipes.get(recipe) instanceof MediaPage ? null : super.getOverlayRenderer(gui, recipe);
    }

    /** Only hide a stock page when its output, layout and ingredients match one of the registered recipes. */
    static boolean keepRecipe(IRecipeHandler handler, int index) {
        boolean shaped = handler.getClass() == ShapedRecipeHandler.class;
        if (!shaped && handler.getClass() != ShapelessRecipeHandler.class) return true;
        PositionedStack output = handler.getResultStack(index);
        if (output == null || Content.id(output.item)
            .isEmpty()) return true;
        for (IRecipe recipe : Recipes.variantRecipes()) {
            if (shaped != (recipe instanceof ShapedOreRecipe)
                || !ItemStack.areItemStacksEqual(recipe.getRecipeOutput(), output.item)
                || !CraftingManager.getInstance()
                    .getRecipeList()
                    .contains(recipe))
                continue;
            List<PositionedStack> grid = handler.getIngredientStacks(index);
            if (recipe instanceof ShapedOreRecipe pattern) {
                // These OC2 patterns are all three columns wide, with no gaps.
                Object[] slots = pattern.getInput();
                if (slots.length == grid.size() && grid.stream()
                    .allMatch(slot -> matchesSlot(slot, slots))) return false;
            } else if (recipe instanceof ShapelessOreRecipe mix) {
                List<Object> slots = mix.getInput();
                if (slots.size() == 2 && grid.size() == 2
                    && sameOptions(grid.get(0), slots.get(0))
                    && sameOptions(grid.get(1), slots.get(1))) return false;
            }
        }
        return true;
    }

    private static boolean matchesSlot(PositionedStack slot, Object[] pattern) {
        int x = (slot.relx - 25) / 18;
        int y = (slot.rely - 6) / 18;
        if (x < 0 || x >= 3 || y < 0 || y * 3 + x >= pattern.length) return false;
        return sameOptions(slot, pattern[y * 3 + x]);
    }

    private static boolean sameOptions(PositionedStack slot, Object expected) {
        if (expected instanceof ItemStack stack) return slot.items.length == 1 && slot.contains(stack);
        if (!(expected instanceof List<?>options) || options.isEmpty()) return false;
        PositionedStack expanded = new PositionedStack(options, slot.relx, slot.rely);
        // Stock usage lookup collapses an ore slot to the queried permutation.
        if (slot.items.length == 1) return expanded.contains(slot.items[0]);
        if (expanded.items.length != slot.items.length) return false;
        for (int i = 0; i < slot.items.length; ++i) {
            if (!expanded.items[i].isItemEqual(slot.items[i])) return false;
        }
        return true;
    }
}
