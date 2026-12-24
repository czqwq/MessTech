package com.refinedmods.refinedstorage.legacy.recipe;

import static com.refinedmods.refinedstorage.legacy.RSContent.stack;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentData;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.oredict.RecipeSorter;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import cpw.mods.fml.common.registry.GameRegistry;

final class WorkbenchRecipes {

    private WorkbenchRecipes() {}

    static void media(String base) {
        // Only loose parts and unassembled enclosures are ingredients. No disk or storage block is ever consumed.
        GameRegistry.addShapelessRecipe(stack(base + "disk", 1), stack("storage_housing", 1), stack(base + "part", 1));
        GameRegistry.addRecipe(
            stack(base + "block", 1),
            "EPE",
            "EME",
            "ERE",
            'E',
            stack("quartz_enriched_iron", 1),
            'P',
            stack(base + "part", 1),
            'M',
            stack("machine_casing", 1),
            'R',
            Items.redstone);
    }

    static void register() {
        RecoloringRecipe.register();
        RecipeSorter.register(
            "refinedstorage:blank",
            BlankRecipe.class,
            RecipeSorter.Category.SHAPELESS,
            "after:forge:shapelessore");
        RecipeSorter.register(
            "refinedstorage:enchanted_upgrade",
            EnchantedUpgrade.class,
            RecipeSorter.Category.SHAPED,
            "after:forge:shapedore before:minecraft:shapeless");

        GameRegistry.addRecipe(
            new BlankRecipe("crafting_grid", stack("grid", 1), stack("advanced_processor", 1), Blocks.crafting_table));
        GameRegistry.addRecipe(
            new BlankRecipe("pattern_grid", stack("grid", 1), stack("advanced_processor", 1), stack("pattern", 1)));
        GameRegistry.addRecipe(new BlankRecipe("fallback_security_card", stack("security_card", 1), Items.paper));

        for (int level = 1; level <= 3; level++) {
            GameRegistry.addRecipe(new EnchantedUpgrade("fortune_" + level + "_upgrade", Enchantment.fortune, level));
        }
        GameRegistry.addRecipe(new EnchantedUpgrade("silk_touch_upgrade", Enchantment.silkTouch, 1));
    }

    /** Forge's normal shapeless matching ignores NBT, including encoded patterns and assigned security cards. */
    private static final class BlankRecipe extends ShapelessOreRecipe {

        private BlankRecipe(String result, Object... parts) {
            super(stack(result, 1), parts);
        }

        @Override
        public boolean matches(InventoryCrafting matrix, World world) {
            if (!super.matches(matrix, world)) return false;
            for (int slot = 0; slot < matrix.getSizeInventory(); slot++) {
                ItemStack input = matrix.getStackInSlot(slot);
                if (input != null && input.hasTagCompound()
                    && !input.getTagCompound()
                        .hasNoTags())
                    return false;
            }
            return true;
        }

        @Override
        public ItemStack getCraftingResult(InventoryCrafting matrix) {
            return matches(matrix, null) ? super.getCraftingResult(matrix) : null;
        }
    }

    /** The book shown by NEI and the book validated on the server use the same enchantment and level. */
    private static final class EnchantedUpgrade extends ShapedOreRecipe {

        private final Enchantment enchantment;
        private final int level;

        private EnchantedUpgrade(String result, Enchantment enchantment, int level) {
            super(
                stack(result, 1),
                "EBE",
                "SUS",
                "EEE",
                'E',
                stack("quartz_enriched_iron", 1),
                'B',
                Items.enchanted_book.getEnchantedItemStack(new EnchantmentData(enchantment, level)),
                'S',
                Blocks.bookshelf,
                'U',
                stack("upgrade", 1));
            this.enchantment = enchantment;
            this.level = level;
        }

        @Override
        public boolean matches(InventoryCrafting matrix, World world) {
            if (!super.matches(matrix, world)) return false;
            ItemStack book = matrix.getStackInRowAndColumn(1, 0);
            var enchantments = EnchantmentHelper.getEnchantments(book);
            if (enchantments.containsKey(Enchantment.fortune.effectId)
                && enchantments.containsKey(Enchantment.silkTouch.effectId)) return false;
            return Integer.valueOf(level)
                .equals(enchantments.get(enchantment.effectId));
        }

        @Override
        public ItemStack getCraftingResult(InventoryCrafting matrix) {
            return matches(matrix, null) ? super.getCraftingResult(matrix) : null;
        }
    }
}
