package com.refinedmods.refinedstorage.legacy.integration.nei;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;

import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.grid.GridScreen;

import codechicken.nei.api.API;
import codechicken.nei.api.IConfigureNEI;
import codechicken.nei.event.NEIConfigsLoadedEvent;
import codechicken.nei.guihook.GuiContainerManager;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.recipe.RecipeCategory;

/** Discovered by NEI on the client. The mod entry point never links NEI or its GUI classes. */
@SideOnly(Side.CLIENT)
public final class NEI_RefinedStorageConfig implements IConfigureNEI {

    @Override
    public void loadConfig() {
        if (Loader.isModLoaded(RefinedStorage.MODID)) MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Parallel NEI plugin loading can race on the overlay maps. Register on the client thread once all
     * plugins, including NotEnoughEnergistics' optional recipe readers, have finished initialization.
     */
    @SubscribeEvent
    public void afterPlugins(NEIConfigsLoadedEvent event) {
        MinecraftForge.EVENT_BUS.unregister(this);
        Minecraft.getMinecraft()
            .func_152344_a(NEI_RefinedStorageConfig::install);
    }

    private static void install() {
        GridHooks hooks = new GridHooks();
        MinecraftForge.EVENT_BUS.register(hooks);
        API.registerNEIGuiHandler(hooks);
        GuiContainerManager.addObjectHandler(hooks);
        API.registerBookmarkContainerHandler(GridScreen.class, hooks);
        API.registerBookmarkContainerHandler(GridScreen.Crafting.class, hooks);
        API.registerBookmarkContainerHandler(GridScreen.Pattern.class, hooks);

        // NEI indexes overlays by the exact screen class. Do not offer transfer on read-only or portable grids.
        // Our handlers fill through the menu, so vanilla's fixed-offset crafting-table renderer is inappropriate.
        CraftingTransfer crafting = new CraftingTransfer();
        for (String id : new String[] { "crafting", "crafting2x2" }) {
            API.registerGuiOverlayHandler(GridScreen.Crafting.class, crafting, id);
            API.registerGuiOverlayHandler(GridScreen.Pattern.class, crafting, id);
        }

        ProcessingTransfer vanilla = ProcessingTransfer.vanilla();
        API.registerGuiOverlayHandler(GridScreen.Pattern.class, vanilla, "smelting");
        API.registerGuiOverlayHandler(GridScreen.Pattern.class, vanilla, "brewing");

        ProcessingTransfer gregtech = ProcessingTransfer.gregtech();
        for (RecipeCategory category : RecipeCategory.ALL_RECIPE_CATEGORIES.values()) {
            if (category.recipeMap.getFrontend()
                .getNEIProperties().registerNEI) {
                API.registerGuiOverlayHandler(GridScreen.Pattern.class, gregtech, category.unlocalizedName);
            }
        }

        if (Loader.isModLoaded("neenergistics")) ExtraProcessingTransfers.register();
    }

    @Override
    public String getName() {
        return "Refined Storage";
    }

    @Override
    public String getVersion() {
        return RefinedStorage.VERSION;
    }
}
