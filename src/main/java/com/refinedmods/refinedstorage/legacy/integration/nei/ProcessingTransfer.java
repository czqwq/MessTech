package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.gui.inventory.GuiContainer;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.IRecipeHandler;
import gregtech.nei.GTNEIDefaultHandler.FixedPositionedStack;

/** The pattern grid accepts processing templates for external machines, never a crafting-table result packet. */
final class ProcessingTransfer extends GridTransfer {

    @FunctionalInterface
    interface Side {

        List<PositionedStack> read(IRecipeHandler handler, int index);
    }

    private final Side inputs;
    private final Side outputs;

    ProcessingTransfer(Side inputs, Side outputs) {
        this.inputs = inputs;
        this.outputs = outputs;
    }

    static ProcessingTransfer vanilla() {
        // Other stacks in furnace recipes are fuels, not results.
        return new ProcessingTransfer(
            IRecipeHandler::getIngredientStacks,
            (handler, index) -> Collections.singletonList(handler.getResultStack(index)));
    }

    static ProcessingTransfer gregtech() {
        // GTNEIDefaultHandler exposes every item and fluid result through getOtherStacks.
        return new ProcessingTransfer(IRecipeHandler::getIngredientStacks, (handler, index) -> {
            List<PositionedStack> result = new ArrayList<>();
            PositionedStack primary = handler.getResultStack(index);
            if (primary != null) result.add(primary);
            List<PositionedStack> others = handler.getOtherStacks(index);
            if (others != null) result.addAll(others);
            return result;
        });
    }

    @Override
    public void overlayRecipe(GuiContainer gui, IRecipeHandler handler, int index, boolean maxTransfer) {
        transferRecipe(gui, handler, index, 1);
    }

    @Override
    public int transferRecipe(GuiContainer gui, IRecipeHandler handler, int index, int multiplier) {
        if (!(gui instanceof GridScreen.Pattern grid) || grid.modal()
            || !(gui.inventorySlots instanceof GridContainer menu)) return 0;
        int batches = Math.max(1, multiplier);
        List<ResourceAmount> in;
        List<ResourceAmount> out;
        try {
            in = side(inputs.read(handler, index), true, batches);
            out = side(outputs.read(handler, index), false, batches);
        } catch (RuntimeException | LinkageError incompatibleHandler) {
            RefinedStorage.LOG
                .warn("Could not read the NEI recipe from {}", handler.getHandlerId(), incompatibleHandler);
            message(grid, "unsupported");
            return 0;
        }
        if (in == null || out == null) {
            message(grid, "too_large");
        } else if (in.isEmpty() || out.isEmpty()) {
            message(grid, "unsupported");
        } else if (!menu.matrix.transferProcessing(in, out)) {
            message(grid, "too_large");
        }
        // No real items were transferred. The pattern becomes real only after a separate encode action.
        return 0;
    }

    private static List<ResourceAmount> side(List<PositionedStack> stacks, boolean input, int batches) {
        if (stacks == null) return Collections.emptyList();
        List<ResourceAmount> result = new ArrayList<>();
        for (PositionedStack slot : stacks) {
            if (slot == null) continue;
            if (input && excluded(slot)) continue;
            // GT's ParallelHelper always produces the integer part of a chance, e.g. 250% yields
            // two guaranteed copies. A task waiting for the optional third copy could stall forever.
            long copies = 1;
            if (!input) {
                if (slot.getChance() < PositionedStack.CHANCE_FULL) continue;
                if (slot instanceof FixedPositionedStack) copies = slot.getChance() / PositionedStack.CHANCE_FULL;
            }
            Ingredient value = ingredient(slot);
            if (value == null || value.amount() < 0) return Collections.emptyList();
            if (value.amount() == 0) continue;
            long limit = RSPattern.limit(value.key());
            long remainingSlots = RSPattern.PROCESSING_SLOTS - result.size();
            if (limit <= 0 || value.amount() > limit * remainingSlots / batches / copies) return null;
            long remaining = value.amount() * batches * copies;
            while (remaining > 0) {
                long part = Math.min(remaining, limit);
                result.add(new ResourceAmount(value.key(), part));
                remaining -= part;
            }
        }
        return result;
    }
}
