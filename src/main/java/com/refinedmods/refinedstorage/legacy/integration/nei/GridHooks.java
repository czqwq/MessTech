package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;

import org.lwjgl.input.Mouse;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.automation.RegulatorScreen;
import com.refinedmods.refinedstorage.legacy.device.DeviceScreen;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.LayoutManager;
import codechicken.nei.api.IBookmarkContainerHandler;
import codechicken.nei.api.INEIGuiHandler;
import codechicken.nei.guihook.IContainerObjectHandler;
import codechicken.nei.recipe.GuiOverlayButton;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.GuiRecipeButton;
import codechicken.nei.recipe.StackInfo;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** NEI receives hover targets for R/U and bookmarks, while the terminals keep their own quantity tooltips. */
public final class GridHooks implements INEIGuiHandler, IContainerObjectHandler, IBookmarkContainerHandler {

    private WeakReference<GridScreen> previous = new WeakReference<>(null);
    private int syncMode;
    private String previousGrid = "";
    private String previousNei = "";

    @SubscribeEvent
    public void recipeButtons(GuiRecipeButton.UpdateRecipeButtonsEvent.Post event) {
        if (!(event.gui instanceof GuiRecipe<?>recipe) || !(recipe.firstGui instanceof GridScreen.Crafting grid))
            return;
        // Leave custom buttons and unrelated recipe pages alone, including processing patterns.
        for (int i = 0; i < event.buttonList.size(); i++) {
            GuiRecipeButton button = event.buttonList.get(i);
            if (button instanceof GuiOverlayButton fill && fill.getClass() == GuiOverlayButton.class
                && fill.firstGui == grid
                && fill.handlerRef.getOverlayHandler(grid) instanceof CraftingTransfer) {
                event.buttonList.set(i, new CraftingRequestButton(grid, fill));
            }
        }
    }

    @Override
    public boolean hideItemPanelSlot(GuiContainer gui, int x, int y, int width, int height) {
        return gui instanceof GridScreen grid && grid.overlaps(x, y, width, height);
    }

    private static boolean supports(GuiContainer gui) {
        return gui instanceof GridScreen || gui instanceof DeviceScreen || gui instanceof RegulatorScreen;
    }

    @Override
    public boolean handleDragNDrop(GuiContainer gui, int x, int y, ItemStack stack, int button) {
        if (!supports(gui) || stack == null) return false;
        Ingredient ingredient = Ingredient.read(stack, stack.stackSize);
        if (ingredient == null) return false;
        RSKey key = ingredient.key();
        // An unmeasured fluid from the item panel has no explicit amount. Recipe entries retain exact mB.
        long amount = key.isFluid() && ingredient.amount() == 0 ? FluidContainerRegistry.BUCKET_VOLUME
            : Math.max(1, ingredient.amount());
        if (button == 1) amount = 1;
        boolean accepted;
        if (gui instanceof GridScreen grid) accepted = !grid.modal() && grid.drop(x, y, key, amount);
        else if (gui instanceof DeviceScreen device) accepted = device.drop(x, y, key, amount);
        else accepted = ((RegulatorScreen) gui).drop(x, y, key, amount);
        // This is NEI's drag cursor. Never touch the player's cursor or send a vanilla slot write.
        if (accepted) stack.stackSize = 0;
        return accepted;
    }

    private static RSKey hovered(GuiContainer gui, int x, int y) {
        if (gui instanceof GridScreen grid && !grid.modal()) return grid.keyAt(x, y);
        if (gui instanceof DeviceScreen device) return device.keyAt(x, y);
        if (gui instanceof RegulatorScreen regulator) return regulator.keyAt(x, y);
        return null;
    }

    @Override
    public ItemStack getStackUnderMouse(GuiContainer gui, int x, int y) {
        return Ingredient.display(hovered(gui, x, y));
    }

    @Override
    public boolean objectUnderMouse(GuiContainer gui, int x, int y) {
        return gui instanceof GridScreen grid && grid.modal() || hovered(gui, x, y) != null;
    }

    @Override
    public boolean shouldShowTooltip(GuiContainer gui) {
        if (!supports(gui)) return true;
        int x = Mouse.getX() * gui.width / Math.max(1, gui.mc.displayWidth);
        int y = gui.height - 1 - Mouse.getY() * gui.height / Math.max(1, gui.mc.displayHeight);
        return !objectUnderMouse(gui, x, y);
    }

    @Override
    public void guiTick(GuiContainer gui) {
        if (!(gui instanceof GridScreen grid) || grid.modal() || LayoutManager.searchField == null) return;
        int mode = grid.syncSearch();
        if (mode == 0) {
            syncMode = 0;
            return;
        }
        boolean initial = mode != syncMode || previous.get() != grid;
        String text = grid.search();
        String nei = LayoutManager.searchField.text();
        if (!text.equals(nei)) {
            boolean fromGrid = initial ? grid.searching() && !text.isEmpty() : !text.equals(previousGrid);
            if (fromGrid || mode == 1 && initial) {
                LayoutManager.searchField.setText(text);
            } else if (mode == 2 && (initial || !nei.equals(previousNei))) {
                grid.search(nei);
            }
        }
        // Both editors can truncate input independently. Read it back after the write to avoid a feedback loop.
        if (initial) previous = new WeakReference<>(grid);
        syncMode = mode;
        previousGrid = grid.search();
        previousNei = LayoutManager.searchField.text();
    }

    @Override
    public void load(GuiContainer gui) {}

    @Override
    public void refresh(GuiContainer gui) {}

    @Override
    public List<ItemStack> getStorageStacks(GuiContainer gui) {
        if (!(gui instanceof GridScreen grid) || !grid.ready() || grid.modal()) return Collections.emptyList();
        List<ItemStack> result = new ArrayList<>();
        for (RSKey key : grid.keys()) {
            if (key.isFluid()) continue;
            long available = grid.stored(key);
            if (available > 0) result.add(key.item((int) Math.min(Integer.MAX_VALUE, available)));
        }
        return result;
    }

    @Override
    public void pullBookmarkItemsFromContainer(GuiContainer gui, ArrayList<ItemStack> items) {
        if (!(gui instanceof GridScreen grid) || !grid.ready() || grid.modal()) return;
        // Upper bound even when a bookmark contains a huge multiplier. Each request is an ordinary grid
        // extraction into inventory and is subject to the same server-side capacity, power and access checks.
        int remaining = gui.mc.thePlayer.inventory.mainInventory.length;
        for (ItemStack stack : items) {
            if (stack == null || stack.stackSize <= 0 || StackInfo.isFluidDisplayItem(stack)) continue;
            RSKey key = Ingredient.item(stack);
            if (key == null) continue;
            long count = Math.min(stack.stackSize, grid.stored(key));
            int limit = Math.min(64, key.limit());
            while (count > 0) {
                if (remaining-- <= 0) return;
                int amount = (int) Math.min(count, limit);
                grid.pull(key, amount);
                count -= amount;
            }
        }
    }
}
