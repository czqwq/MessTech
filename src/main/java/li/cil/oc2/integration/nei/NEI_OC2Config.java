/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.nei;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;

import codechicken.nei.ItemList;
import codechicken.nei.NEIClientConfig;
import codechicken.nei.VisiblityData;
import codechicken.nei.api.API;
import codechicken.nei.api.IConfigureNEI;
import codechicken.nei.api.INEIGuiAdapter;
import codechicken.nei.event.NEIRegisterHandlerInfosEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.OC2;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.recipe.Recipes;

/** Discovered by NEI on the physical client. Common OC2 registration has no NEI dependency. */
@SideOnly(Side.CLIENT)
public final class NEI_OC2Config implements IConfigureNEI {

    private long catalog;
    private boolean linux;
    private int refreshDelay;
    private List<String> imageNames;

    @Override
    public void loadConfig() {
        if (!Loader.isModLoaded(OC2.MOD_ID)) return;
        catalog = MediaImages.catalogVersion();
        linux = Recipes.clientLinuxAvailable();
        imageNames = imageNames();
        VariantRecipeHandler crafting = new VariantRecipeHandler();
        HardwareRecipeHandler hardware = new HardwareRecipeHandler();
        API.registerRecipeHandler(crafting);
        API.registerUsageHandler(crafting);
        API.registerRecipeHandler(hardware);
        API.registerUsageHandler(hardware);
        API.addRecipeFilter(() -> VariantRecipeHandler::keepRecipe);
        // NEI loads plugins in parallel, after the initial handler info event. Install the two tab icons on
        // the client thread and listen for subsequent reloads of NEI's handler info.
        Minecraft.getMinecraft()
            .func_152344_a(() -> {
                registerTabs(new NEIRegisterHandlerInfosEvent());
                MinecraftForge.EVENT_BUS.register(this);
                FMLCommonHandler.instance()
                    .bus()
                    .register(this);
                API.registerNEIGuiHandler(new INEIGuiAdapter() {

                    @Override
                    public VisiblityData modifyVisiblity(GuiContainer gui, VisiblityData visibility) {
                        if (gui.inventorySlots instanceof MachineContainer machine && machine.hardwareSlots() == 0) {
                            visibility.showNEI = false;
                        }
                        return visibility;
                    }
                });
            });
    }

    @SubscribeEvent
    public void registerTabs(NEIRegisterHandlerInfosEvent event) {
        event.registerHandlerInfo(
            VariantRecipeHandler.class,
            getName(),
            OC2.MOD_ID,
            b -> b.setDisplayStack(Content.stack("flash_memory")));
        event.registerHandlerInfo(
            HardwareRecipeHandler.class,
            getName(),
            OC2.MOD_ID,
            b -> b.setDisplayStack(Content.stack("computer")));
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || Minecraft.getMinecraft().thePlayer == null) return;
        long current = MediaImages.catalogVersion();
        boolean available = Recipes.clientLinuxAvailable();
        if (catalog != current || linux != available) {
            catalog = current;
            linux = available;
            refreshDelay = 10;
        }
        if (refreshDelay == 0 || !ItemList.loadFinished || !NEIClientConfig.isEnabled() || --refreshDelay > 0) return;
        // NEI's refreshItems only sorts the old subitems. Only re-index the pack if new stacks or searchable
        // names are needed. Reconnecting to an unchanged server should not re-scan every registered item.
        List<String> updated = imageNames();
        if (!imageNames.equals(updated) || !currentItems()) ItemList.loadItems.restart();
        imageNames = updated;
    }

    private static List<String> imageNames() {
        List<String> names = new ArrayList<>();
        for (MediaImages.Descriptor image : MediaImages.customImages()) {
            names.add(image.id);
            names.add(image.name);
        }
        return names;
    }

    private static boolean currentItems() {
        for (String id : new String[] { "computer", "robot", "flash_memory", "floppy", "hard_drive_small",
            "hard_drive_medium", "hard_drive_large" }) {
            Item item = Content.item(id);
            List<ItemStack> expected = new ArrayList<>();
            item.getSubItems(item, Content.TAB, expected);
            List<ItemStack> loaded = ItemList.itemMap.get(item);
            if (loaded.size() != expected.size()) return false;
            for (int i = 0; i < expected.size(); ++i) {
                if (!ItemStack.areItemStacksEqual(expected.get(i), loaded.get(i))) return false;
            }
        }
        return true;
    }

    @Override
    public String getName() {
        return "OpenComputers II";
    }

    @Override
    public String getVersion() {
        return Loader.instance()
            .getIndexedModList()
            .get(OC2.MOD_ID)
            .getVersion();
    }
}
