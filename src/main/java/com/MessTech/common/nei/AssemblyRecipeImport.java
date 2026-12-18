package com.MessTech.common.nei;

import java.io.IOException;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.util.StatCollector;

import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflow;
import com.cleanroommc.modularui.api.IMuiScreen;

import codechicken.nei.recipe.GuiOverlayButton;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.GuiRecipeButton;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import gregtech.nei.GTNEIDefaultHandler;

/** BoxPlusPlus-style NEI overlay entry; the server resolves the native recipe and installed machine. */
public final class AssemblyRecipeImport {

    public static final String ACTION = "assemblyNEIImport";
    public static final String PANEL = "assemblyImporter";

    public static void openPool(String pool) {
        if (pool != null && !pool.isEmpty()) codechicken.nei.recipe.GuiCraftingRecipe.openRecipeGui(pool);
    }

    private static boolean eligible(GuiContainer gui) {
        return gui instanceof IMuiScreen mui && "aicIntegratedAssembly".equals(
            mui.getScreen()
                .getMainPanel()
                .getName());
    }

    @SubscribeEvent
    public void updateButtons(GuiRecipeButton.UpdateRecipeButtonsEvent.Post event) {
        if (!(event.gui instanceof GuiRecipe<?>gui) || !eligible(gui.firstGui)
            || !(event.handlerRef.handler instanceof GTNEIDefaultHandler)) return;
        for (int i = 0; i < event.buttonList.size(); i++) {
            if (event.buttonList.get(i) instanceof GuiOverlayButton button && !(button instanceof ImportButton))
                event.buttonList.set(i, new ImportButton(button));
        }
    }

    private static final class ImportButton extends GuiOverlayButton {

        private ImportButton(GuiOverlayButton original) {
            super(original.firstGui, original.handlerRef, original.xPosition, original.yPosition);
            displayString = "↓";
            setRequireShiftForOverlayRecipe(false);
        }

        @Override
        public boolean canFillCraftingGrid() {
            return true;
        }

        @Override
        public boolean hasOverlay() {
            return true;
        }

        @Override
        public void mouseReleased(int x, int y) {
            if (!eligible(firstGui) || !(handlerRef.handler instanceof GTNEIDefaultHandler handler)) return;
            if (!(handler.arecipes
                .get(handlerRef.recipeIndex) instanceof GTNEIDefaultHandler.CachedDefaultRecipe recipe)) return;
            var sync = ((IMuiScreen) firstGui).getScreen()
                .getSyncManager()
                .getMainPSM();
            var tag = AssemblyWorkflow.signature(recipe.mRecipe);
            var pool = handler.getRecipeMap();
            if (pool == gregtech.api.recipe.RecipeMaps.cutterFakeRecipes)
                pool = gregtech.api.recipe.RecipeMaps.cutterRecipes;
            tag.setString("assemblyPool", pool.unlocalizedName);
            sync.callSyncedAction(ACTION, buffer -> {
                try {
                    buffer.writeNBTTagCompoundToBuffer(tag);
                } catch (IOException invalid) {
                    throw new IllegalArgumentException("Recipe signature", invalid);
                }
            });
            Minecraft.getMinecraft()
                .displayGuiScreen(firstGui);
            var panel = sync.findPanelHandlerNullable(PANEL);
            if (panel != null) panel.openPanel();
        }

        @Override
        public java.util.List<String> handleTooltip(java.util.List<String> tooltip) {
            tooltip.add(StatCollector.translateToLocal("aic.assembly.import.neiTooltip"));
            return tooltip;
        }
    }
}
