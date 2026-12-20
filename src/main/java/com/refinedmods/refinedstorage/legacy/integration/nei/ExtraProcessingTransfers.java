package com.refinedmods.refinedstorage.legacy.integration.nei;

import com.github.vfyjxf.nee.processor.IRecipeProcessor;
import com.github.vfyjxf.nee.processor.RecipeProcessor;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.api.API;
import codechicken.nei.recipe.RecipeInfo;

/** Only loaded when NotEnoughEnergistics is installed. Reuse its mod-specific ingredient readers, not AE packets. */
final class ExtraProcessingTransfers {

    private ExtraProcessingTransfers() {}

    static void register() {
        for (IRecipeProcessor processor : RecipeProcessor.recipeProcessors) {
            if (processor == null) continue;
            try {
                register(processor);
            } catch (RuntimeException | LinkageError incompatibleProcessor) {
                RefinedStorage.LOG.warn(
                    "Could not register the NEI recipe processor {}",
                    processor.getClass()
                        .getName(),
                    incompatibleProcessor);
            }
        }
    }

    private static void register(IRecipeProcessor processor) {
        for (String id : processor.getAllOverlayIdentifier()) {
            // A null identifier is shared by unrelated handlers. Do not claim arbitrary recipe pages.
            if (id == null || id.isEmpty()
                || id.equals("null")
                || id.equals("fuel")
                || RecipeInfo.hasOverlayHandler(GridScreen.Pattern.class, id)) continue;
            ProcessingTransfer transfer = new ProcessingTransfer(
                (handler, index) -> processor.getRecipeInput(handler, index, id),
                (handler, index) -> processor.getRecipeOutput(handler, index, id));
            API.registerGuiOverlayHandler(GridScreen.Pattern.class, transfer, id);
        }
    }
}
