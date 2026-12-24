/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.nei;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;

import codechicken.nei.PositionedStack;
import codechicken.nei.recipe.TemplateRecipeHandler;
import li.cil.oc2.Content;

/** The same preinstalled examples exposed in the creative tab, assembled by hand in the hardware GUI. */
public final class HardwareRecipeHandler extends TemplateRecipeHandler {

    @Override
    public String getRecipeName() {
        return StatCollector.translateToLocal("oc2.nei.hardware");
    }

    @Override
    public void loadCraftingRecipes(String id, Object... results) {
        if ("all".equals(id)) load(null, null);
        else super.loadCraftingRecipes(id, results);
    }

    @Override
    public void loadCraftingRecipes(ItemStack result) {
        String kind = Content.id(result);
        if ("computer".equals(kind) || "robot".equals(kind)) load(result, null);
    }

    @Override
    public void loadUsageRecipes(ItemStack ingredient) {
        if (!Content.id(ingredient)
            .isEmpty()) load(null, ingredient);
    }

    private void load(ItemStack result, ItemStack ingredient) {
        for (String kind : new String[] { "computer", "robot" }) {
            ItemStack base = Content.stack(kind);
            List<ItemStack> examples = new ArrayList<>();
            base.getItem()
                .getSubItems(base.getItem(), Content.TAB, examples);
            for (ItemStack example : examples) {
                if (!example.hasTagCompound() || result != null && !RecipeSubtype.same(example, result)) continue;
                NBTTagCompound data = example.getTagCompound();
                if ("robot".equals(kind)) data = data.getCompoundTag("Robot");
                NBTTagList slots = data.getTagList("Hardware", 10);
                // A server can withdraw an image between subitem enumeration and this background NEI query.
                if (slots.tagCount() == 0 || !RecipeSubtype.installedImagesAvailable(slots)) continue;
                Installation page = new Installation(base, slots, example);
                if (ingredient == null || page.parts.stream()
                    .anyMatch(p -> RecipeSubtype.same(p.item, ingredient))) {
                    arecipes.add(page);
                }
            }
        }
    }

    private final class Installation extends CachedRecipe {

        private final List<PositionedStack> parts = new ArrayList<>();
        private final PositionedStack result;

        private Installation(ItemStack base, NBTTagList slots, ItemStack example) {
            parts.add(new PositionedStack(base, 4, 17));
            int columns = (slots.tagCount() + 1) / 2;
            int left = 78 - columns * 9;
            for (int i = 0; i < slots.tagCount(); ++i) {
                ItemStack part = ItemStack.loadItemStackFromNBT(slots.getCompoundTagAt(i));
                if (part != null) parts.add(new PositionedStack(part, left + i % columns * 18, 8 + i / columns * 18));
            }
            result = new PositionedStack(example, 145, 17);
        }

        @Override
        public List<PositionedStack> getIngredients() {
            return parts;
        }

        @Override
        public PositionedStack getResult() {
            return result;
        }
    }

    @Override
    public String getGuiTexture() {
        return "textures/gui/container/inventory.png";
    }

    @Override
    public void drawBackground(int recipe) {
        for (PositionedStack part : getIngredientStacks(recipe)) frame(part);
        frame(getResultStack(recipe));
        Gui.drawRect(28, 24, 35, 26, 0xFF545454);
        Gui.drawRect(31, 21, 33, 29, 0xFF545454);
        Gui.drawRect(120, 24, 133, 26, 0xFF545454);
        for (int i = 0; i < 5; i++) Gui.drawRect(129 + i, 20 + i, 130 + i, 30 - i, 0xFF545454);
    }

    private static void frame(PositionedStack slot) {
        int x = slot.relx;
        int y = slot.rely;
        Gui.drawRect(x - 1, y - 1, x + 17, y + 17, 0xFFFFFFFF);
        Gui.drawRect(x - 1, y - 1, x + 16, y + 16, 0xFF373737);
        Gui.drawRect(x, y, x + 16, y + 16, 0xFF8B8B8B);
    }

    @Override
    public void drawForeground(int recipe) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        String label = StatCollector.translateToLocal("oc2.nei.install");
        font.drawString(label, (166 - font.getStringWidth(label)) / 2, 48, 0x404040);
    }
}
