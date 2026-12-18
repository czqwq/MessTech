package com.MessTech.common.nei;

import java.awt.Point;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.MessTech.common.items.MTItemList;
import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.items.MTItems;
import com.MessTech.common.machine.AIC.MTEAICModuleBase;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.GuiRecipe;
import codechicken.nei.recipe.TemplateRecipeHandler;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.RecipeMapWorkable;

/** The material page and packaging transaction read the same native structure catalogue. */
public final class AssemblyStructureNEIHandler extends TemplateRecipeHandler {

    public static final String ID = "messtech.assembly.structure";
    private static final int MATERIALS_PER_PAGE = 40;

    @Override
    public String getRecipeName() {
        return tr("nei.title");
    }

    @Override
    public String getGuiTexture() {
        return "messtech:textures/items/processing_module_packed.png";
    }

    @Override
    public String getOverlayIdentifier() {
        return ID;
    }

    @Override
    public int getRecipeHeight(int recipe) {
        return 188;
    }

    private static String tr(String suffix) {
        return StatCollector.translateToLocal("aic.assembly." + suffix);
    }

    private final class StructureRecipe extends CachedRecipe {

        private final ItemStack controller;
        private final boolean debug;
        private int profile;
        private int materialPage;
        private AssemblyMachineCatalog.Configuration configuration;
        private String error = "";

        private StructureRecipe(ItemStack controller, int profile, boolean debug) {
            this.controller = controller.copy();
            this.profile = profile;
            this.debug = debug;
            refresh();
        }

        private void refresh() {
            try {
                configuration = debug ? AssemblyMachineCatalog.debugConfiguration(controller, profile)
                    : AssemblyMachineCatalog.configuration(controller, profile);
                error = "";
            } catch (RuntimeException unsupported) {
                configuration = null;
                error = tr("pack.unsupported");
            }
        }

        private int groupFor(ItemStack stack) {
            if (stack != null && configuration != null) {
                for (int i = 0; i < configuration.selectedItems()
                    .size(); i++) {
                    ItemStack selected = configuration.selectedItems()
                        .get(i);
                    if (selected.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(selected, stack))
                        return Math.min(
                            i,
                            configuration.selection()
                                .size() - 1);
                }
            }
            return -1;
        }

        private int pageCount() {
            return configuration == null ? 1
                : Math.max(
                    1,
                    (configuration.materials()
                        .stacks()
                        .size() + MATERIALS_PER_PAGE
                        - 1) / MATERIALS_PER_PAGE);
        }

        @Override
        public PositionedStack getResult() {
            if (configuration == null) return null;
            ItemStack preview = MTItemProcessingModule.create(configuration, 1, debug);
            preview.getTagCompound()
                .getCompoundTag("assembly")
                .setBoolean("display", true);
            return new PositionedStack(preview, 143, 19);
        }

        @Override
        public List<PositionedStack> getIngredients() {
            List<PositionedStack> items = new ArrayList<>();
            items.add(
                new PositionedStack(
                    (debug ? MTItems.debugProcessingModule : MTItems.processingModule).blankStack(),
                    4,
                    19));
            if (configuration == null) return items;
            var materials = configuration.materials()
                .stacks();
            int start = materialPage * MATERIALS_PER_PAGE;
            for (int i = start; i < Math.min(materials.size(), start + MATERIALS_PER_PAGE); i++) {
                var resource = (IAEItemStack) materials.get(i);
                ItemStack stack = resource.getItemStack();
                stack.stackSize = (int) Math.min(Integer.MAX_VALUE, resource.getStackSize());
                items.add(new PositionedStack(stack, 4 + (i - start) % 8 * 20, 51 + (i - start) / 8 * 20));
            }
            return items;
        }

        @Override
        public List<PositionedStack> getOtherStacks() {
            return List.of(new PositionedStack(controller, 38, 19));
        }
    }

    private void add(ItemStack controller, int profile, boolean includeUnsupported) {
        add(controller, profile, includeUnsupported, false);
    }

    private void add(ItemStack controller, int profile, boolean includeUnsupported, boolean debug) {
        if (controller == null) return;
        StructureRecipe recipe = new StructureRecipe(controller, profile, debug);
        if (includeUnsupported || recipe.configuration != null) arecipes.add(recipe);
    }

    private void all() {
        for (IMetaTileEntity machine : GregTechAPI.METATILEENTITIES) {
            if (!AssemblyMachineCatalog.supportedController(machine) || machine instanceof MTEAICModuleBase) continue;
            add(machine.getStackForm(1), 1, false);
        }
    }

    private void allDebug() {
        for (IMetaTileEntity machine : GregTechAPI.METATILEENTITIES) {
            if (!(machine instanceof RecipeMapWorkable) || machine instanceof MTEAICModuleBase) continue;
            add(machine.getStackForm(1), 1, false, true);
        }
    }

    @Override
    public void loadCraftingRecipes(String output, Object... results) {
        if (ID.equals(output)) all();
        else super.loadCraftingRecipes(output, results);
    }

    @Override
    public void loadCraftingRecipes(ItemStack result) {
        if (result == null || !(result.getItem() instanceof MTItemProcessingModule module)) return;
        if (!result.hasTagCompound() || !result.getTagCompound()
            .hasKey("assembly")) {
            if (module.isDebugVariant()) allDebug();
            else all();
            return;
        }
        var tag = result.getTagCompound()
            .getCompoundTag("assembly");
        ItemStack controller = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("controller"));
        if (controller == null) return;
        StructureRecipe recipe = new StructureRecipe(controller, tag.getInteger("profile"), module.isDebugVariant());
        if (!module.isDebugVariant() && MTItemProcessingModule.isPacked(result)) {
            try {
                recipe.configuration = AssemblyMachineCatalog.resolve(result);
                if (recipe.configuration == null) recipe.error = tr("module.repack");
            } catch (RuntimeException outdated) {
                recipe.error = tr("module.repack");
            }
        }
        arecipes.add(recipe);
    }

    @Override
    public void loadUsageRecipes(ItemStack ingredient) {
        if (ingredient == null) return;
        if (ingredient.getItem() instanceof MTItemProcessingModule
            || ItemStack.areItemStacksEqual(ingredient, MTItemList.MTAICAssemblyModule.get(1))) {
            loadCraftingRecipes(
                ingredient.getItem() instanceof MTItemProcessingModule ? ingredient
                    : MTItems.processingModule.blankStack());
            return;
        }
        IMetaTileEntity machine = gregtech.common.blocks.ItemMachines.getMetaTileEntity(ingredient);
        if (AssemblyMachineCatalog.supportedController(machine)) add(ingredient, 1, true);
    }

    @Override
    public void drawBackground(int index) {
        Gui.drawRect(0, 0, 166, 188, 0xFF101923);
        StructureRecipe recipe = (StructureRecipe) arecipes.get(index);
        for (PositionedStack stack : recipe.getIngredients()) Gui.drawRect(
            stack.relx - 1,
            stack.rely - 1,
            stack.relx + 17,
            stack.rely + 17,
            recipe.groupFor(stack.item) >= 0 ? 0xFF217B74 : 0xFF284151);
        Gui.drawRect(142, 18, 160, 36, 0xFF284151);
        Gui.drawRect(2, 155, 164, 170, 0xFF284151);
    }

    @Override
    public void drawForeground(int index) {
        StructureRecipe recipe = (StructureRecipe) arecipes.get(index);
        var font = Minecraft.getMinecraft().fontRenderer;
        font.drawString(font.trimStringToWidth(recipe.controller.getDisplayName(), 158), 4, 4, 0x63DECA);
        font.drawString("→", 118, 23, 0x63DECA);
        font.drawString(tr("nei.materials"), 4, 40, 0xE1EDF4);
        font.drawString("‹ " + tr("pack.profile") + " " + recipe.profile + " ›", 5, 159, 0xE1EDF4);
        font.drawString("‹ " + (recipe.materialPage + 1) + "/" + recipe.pageCount() + " ›", 111, 159, 0xE1EDF4);
        if (recipe.configuration != null) font.drawString(
            StatCollector.translateToLocalFormatted("aic.assembly.nei.heat", recipe.configuration.heat()),
            4,
            176,
            0x63DECA);
        else font.drawString(tr("nei.unsupported"), 4, 176, 0xFF8D85);
    }

    @Override
    public boolean mouseClicked(GuiRecipe<?> gui, int button, int index) {
        Point mouse = gui.getRecipeMousePosition(index);
        StructureRecipe recipe = (StructureRecipe) arecipes.get(index);
        if (mouse.y >= 51 && mouse.y < 149 && (button == 0 || button == 1)) {
            for (PositionedStack stack : recipe.getIngredients()) {
                if (mouse.x < stack.relx || mouse.x >= stack.relx + 16
                    || mouse.y < stack.rely
                    || mouse.y >= stack.rely + 16) continue;
                int group = recipe.groupFor(stack.item);
                if (group < 0) break;
                recipe.configuration = recipe.configuration.cycle(group, button == 0 ? 1 : -1);
                recipe.materialPage = Math.min(recipe.materialPage, recipe.pageCount() - 1);
                return true;
            }
        }
        if (mouse.y < 155 || mouse.y >= 171) return super.mouseClicked(gui, button, index);
        if (mouse.x < 100) {
            int direction = mouse.x < 48 ? -1 : 1;
            recipe.profile = Math.clamp(recipe.profile + direction * (button == 1 ? 16 : 1), 1, 256);
            recipe.materialPage = 0;
            recipe.refresh();
        } else recipe.materialPage = Math.floorMod(recipe.materialPage + (mouse.x < 134 ? -1 : 1), recipe.pageCount());
        return true;
    }

    @Override
    public List<String> handleTooltip(GuiRecipe<?> gui, List<String> tooltip, int index) {
        StructureRecipe recipe = (StructureRecipe) arecipes.get(index);
        Point mouse = gui.getRecipeMousePosition(index);
        if (mouse.y >= 155) {
            tooltip.add(tr("nei.profileHelp"));
            if (!recipe.error.isEmpty()) tooltip.add(recipe.error);
        }
        return tooltip;
    }

    @Override
    public List<String> handleItemTooltip(GuiRecipe<?> gui, ItemStack stack, List<String> tooltip, int index) {
        // NEI also calls this when the cursor is over empty space.
        if (stack == null || stack.getItem() == null) return tooltip;
        StructureRecipe recipe = (StructureRecipe) arecipes.get(index);
        if (recipe.configuration == null) return tooltip;
        int group = recipe.groupFor(stack);
        if (group >= 0) {
            tooltip.add(
                StatCollector.translateToLocalFormatted(
                    "aic.assembly.pack.option",
                    recipe.configuration.selection()
                        .get(group) + 1,
                    recipe.configuration.groupSizes()
                        .get(group)));
            tooltip.add(tr("nei.groupHelp"));
        }
        for (var material : recipe.configuration.materials()
            .stacks()) {
            if (material.equals(AEItemStack.create(stack))) {
                tooltip.add(
                    StatCollector.translateToLocalFormatted(
                        "aic.assembly.nei.amount",
                        String.format("%,d", material.getStackSize())));
                break;
            }
        }
        return tooltip;
    }
}
