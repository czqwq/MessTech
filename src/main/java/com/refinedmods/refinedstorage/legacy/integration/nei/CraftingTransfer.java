package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;
import com.refinedmods.refinedstorage.legacy.matrix.GridMatrix;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.GuiOverlayButton.ItemOverlayState;
import codechicken.nei.recipe.IRecipeHandler;
import codechicken.nei.recipe.StackInfo;

/** Transfer shaped inputs, including holes, or the 3x3 layout chosen by NEI for a shapeless recipe. */
final class CraftingTransfer extends GridTransfer {

    private static final int OPTIONS = 64;
    private static final int PITCH = 18;

    @Override
    public void overlayRecipe(GuiContainer gui, IRecipeHandler handler, int index, boolean maxTransfer) {
        if (!(gui instanceof GridScreen grid) || grid.modal() || !(gui.inventorySlots instanceof GridContainer menu))
            return;
        List<PositionedStack> inputs = handler.getIngredientStacks(index);
        Layout layout = layout(inputs, new Stock(grid));
        if (layout == null) {
            message(grid, "unsupported");
            return;
        }
        List<List<RSKey>> cells = layout.cells();

        // A tag-heavy ore dictionary may exceed the menu packet budget. transferCrafting returns false
        // before any send in that case, so retry with fewer variants while preserving every occupied cell.
        for (int limit = OPTIONS; limit >= 1; limit /= 2) {
            for (int i = 0; i < cells.size(); i++) {
                if (cells.get(i)
                    .size() > limit)
                    cells.set(
                        i,
                        cells.get(i)
                            .subList(0, limit));
            }
            if (menu.matrix.transferCrafting(cells, maxTransfer)) return;
        }
        message(grid, "too_large");
    }

    @Override
    protected List<ItemOverlayState> preview(GridScreen grid, List<PositionedStack> inputs, Stock stock) {
        Layout layout = grid.ready() ? layout(inputs, stock) : null;
        List<ItemOverlayState> result = new ArrayList<>(inputs.size());
        if (layout == null) {
            for (PositionedStack slot : inputs) result.add(new Marker(slot, true, false, false));
            return result;
        }
        // Use the server's allocation algorithm so one flexible ingredient can free a scarce item for another.
        RSKey[] chosen = GridMatrix
            .previewIngredients(layout.cells(), key -> (int) Math.min(Integer.MAX_VALUE, stock.count(key)));
        for (int i = 0; i < inputs.size(); i++) {
            int cell = layout.positions()[i];
            boolean present = chosen[cell] != null;
            boolean craftable = !present && layout.cells()
                .get(cell)
                .stream()
                .anyMatch(grid::craftable);
            result.add(new Marker(inputs.get(i), present, craftable, true));
        }
        return result;
    }

    private record Layout(List<List<RSKey>> cells, int[] positions) {}

    private static Layout layout(List<PositionedStack> inputs, Stock stock) {
        if (inputs == null || inputs.isEmpty() || inputs.size() > 9) return null;
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        for (PositionedStack slot : inputs) {
            if (slot == null) return null;
            left = Math.min(left, slot.relx);
            top = Math.min(top, slot.rely);
        }
        // Keep intentional empty rows/columns on ShapedRecipeHandler's native (25,6) grid.
        // Shifted third-party layouts can also be represented if they use the same pitch.
        if (inputs.stream()
            .allMatch(s -> coordinate(s.relx - 25) && coordinate(s.rely - 6))) {
            left = 25;
            top = 6;
        }
        List<List<RSKey>> cells = new ArrayList<>(Collections.nCopies(9, Collections.emptyList()));
        int[] positions = new int[inputs.size()];
        for (int i = 0; i < inputs.size(); i++) {
            PositionedStack slot = inputs.get(i);
            int dx = slot.relx - left;
            int dy = slot.rely - top;
            if (!coordinate(dx) || !coordinate(dy)) return null;
            int cell = dx / PITCH + 3 * (dy / PITCH);
            List<RSKey> variants = alternatives(slot, stock);
            if (variants.isEmpty() || !cells.get(cell)
                .isEmpty()) return null;
            cells.set(cell, variants);
            positions[i] = cell;
        }
        return new Layout(cells, positions);
    }

    private static boolean coordinate(int delta) {
        return delta >= 0 && delta <= 2 * PITCH && delta % PITCH == 0;
    }

    private static List<RSKey> alternatives(PositionedStack slot, Stock stock) {
        Set<RSKey> keys = new LinkedHashSet<>();
        add(keys, slot.item);
        if (slot.items != null) {
            for (ItemStack stack : slot.items) add(keys, stack);
        }
        List<RSKey> result = new ArrayList<>(keys);
        // Keep the displayed variant first for ties. A broad dictionary must not crowd out stocked variants.
        result.sort(
            Comparator.comparingLong(stock::count)
                .reversed());
        return result.size() <= OPTIONS ? result : result.subList(0, OPTIONS);
    }

    private static void add(Set<RSKey> keys, ItemStack stack) {
        if (stack == null || stack.getItem() == null || StackInfo.isFluidDisplayItem(stack)) return;
        RSKey key = Ingredient.item(stack);
        if (key != null) keys.add(key);
    }
}
