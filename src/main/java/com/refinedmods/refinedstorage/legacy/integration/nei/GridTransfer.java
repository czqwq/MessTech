package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.NEIClientUtils;
import codechicken.nei.PositionedStack;
import codechicken.nei.api.IOverlayHandler;
import codechicken.nei.recipe.GuiOverlayButton.ItemOverlayFormat;
import codechicken.nei.recipe.GuiOverlayButton.ItemOverlayState;
import codechicken.nei.recipe.IRecipeHandler;
import gregtech.nei.GTNEIDefaultHandler.FixedPositionedStack;

/** NEI transfers describe a recipe. Only the server-side matrix can move items or encode a pattern. */
abstract class GridTransfer implements IOverlayHandler {

    @Override
    public boolean requireShiftForOverlayRecipe() {
        return false;
    }

    protected static void message(GridScreen grid, String key) {
        grid.mc.thePlayer.addChatMessage(new ChatComponentTranslation("refinedstorage.nei." + key));
    }

    protected static Ingredient ingredient(PositionedStack stack) {
        if (stack == null || stack.item == null) return null;
        // GT captures realStackSize from the first permutation. It also flattens every rendered item
        // to size one when counts are hidden. Otherwise use the quantity of the selected alternative.
        int count = stack instanceof FixedPositionedStack gt && !gt.renderRealStackSize ? gt.realStackSize
            : stack.item.stackSize;
        return Ingredient.read(stack.item, count);
    }

    protected static boolean excluded(PositionedStack input) {
        // GT special fields include selectors drawn in the input panel, but marked as non-inputs.
        return input instanceof FixedPositionedStack gt && (!gt.isInput() || gt.getChance() == 0
            || gt.isNotConsumed()
            || !gt.isFluid() && !gt.renderRealStackSize && gt.realStackSize == 0);
    }

    @Override
    public List<ItemOverlayState> presenceOverlay(GuiContainer gui, IRecipeHandler handler, int recipe) {
        if (!(gui instanceof GridScreen grid)) return Collections.emptyList();
        List<PositionedStack> inputs = handler.getIngredientStacks(recipe);
        if (inputs == null || inputs.isEmpty()) return Collections.emptyList();
        return preview(grid, inputs, new Stock(grid));
    }

    protected List<ItemOverlayState> preview(GridScreen grid, List<PositionedStack> inputs, Stock stock) {
        List<ItemOverlayState> result = new ArrayList<>(inputs.size());
        for (PositionedStack slot : inputs) {
            if (slot == null || slot.item == null || !grid.ready() || excluded(slot)) {
                result.add(new Marker(slot, true, null, false));
                continue;
            }
            Ingredient displayed = ingredient(slot);
            if (displayed == null || displayed.amount() < 0) {
                result.add(new ItemOverlayState(slot, false));
                continue;
            }
            boolean present = stock.reserve(displayed.key(), displayed.amount());
            RSKey request = !present && grid.craftable(displayed.key()) ? displayed.key() : null;
            result.add(new Marker(slot, present, request, true));
        }
        return result;
    }

    /** Preview the same resources available to a real fill: the network, backpack and occupied crafting slots. */
    protected static final class Stock {

        private final GridScreen grid;
        private final Map<RSKey, Long> counts = new HashMap<>();

        Stock(GridScreen grid) {
            this.grid = grid;
            if (grid instanceof GridScreen.Crafting && grid.inventorySlots instanceof GridContainer menu) {
                for (int i = 0; i < 9; i++) include(menu.context.node.getStackInSlot(i));
            }
            for (ItemStack stack : grid.mc.thePlayer.inventory.mainInventory) include(stack);
        }

        private void include(ItemStack stack) {
            RSKey key = RSKey.of(stack);
            if (key != null && stack.stackSize > 0) {
                counts.put(key, Math.min(Long.MAX_VALUE - stack.stackSize, count(key)) + stack.stackSize);
            }
        }

        long count(RSKey key) {
            return counts.computeIfAbsent(key, grid::stored);
        }

        boolean craftable(RSKey key) {
            return grid.craftable(key);
        }

        boolean reserve(RSKey key, long amount) {
            long available = count(key);
            counts.put(key, Math.max(0, available - amount));
            return available >= amount;
        }
    }

    /** A cyan edge distinguishes missing ingredients which have an autocrafting pattern. */
    protected static final class Marker extends ItemOverlayState {

        final RSKey request;
        private final boolean visible;

        Marker(PositionedStack slot, boolean present, RSKey request, boolean visible) {
            super(slot, present);
            this.request = request;
            this.visible = visible;
        }

        @Override
        public void draw(ItemOverlayFormat format) {
            if (!visible) return;
            if (request == null) {
                super.draw(format);
                return;
            }
            NEIClientUtils.gl2DRenderContext(
                () -> Gui.drawRect(
                    slot.relx,
                    slot.rely + slot.height - 2,
                    slot.relx + slot.width,
                    slot.rely + slot.height,
                    0xFF42CEEF));
        }
    }
}
