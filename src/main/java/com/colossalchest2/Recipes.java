package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;

import cpw.mods.fml.common.registry.GameRegistry;

final class Recipes {

    static void registerSimple() {
        Object[] materials = { "plankWood", "ingotCopper", "ingotIron", "ingotGold", "gemDiamond" };
        for (Tier tier : Tier.BUILT_IN) {
            if (Tier.BUILT_IN.indexOf(tier) < materials.length) {
                shaped(
                    new ItemStack(tier.wall, 2),
                    "XXX",
                    "XLX",
                    "XXX",
                    'X',
                    materials[Tier.BUILT_IN.indexOf(tier)],
                    'L',
                    "logWood");
            }
            mix(new ItemStack(tier.core), tier.wall, Blocks.chest);
        }
        shaped(new ItemStack(Tier.OBSIDIAN.wall, 4), "DOD", "O O", "DOD", 'D', Tier.DIAMOND.wall, 'O', Blocks.obsidian);
        ItemStack scrap = GameRegistry.findItemStack("etfuturum", "netherite_scrap", 1);
        if (scrap != null) mix(new ItemStack(Tier.NETHERITE.wall, 2), Tier.OBSIDIAN.wall, "ingotGold", scrap);
        mix(new ItemStack(Part.INTERFACE.block), WALL, Blocks.hopper);
        mix(new ItemStack(Part.VOID.block), Part.INTERFACE.block, Blocks.cactus);
        mix(new ItemStack(Part.DISPLAY.block), WALL, Items.item_frame);
        mix(new ItemStack(Part.REDSTONE.block), WALL, Items.comparator);
        mix(new ItemStack(Part.MAGNET.block), WALL, Items.ender_pearl, "ingotIron", Items.redstone);
        mix(new ItemStack(Part.MINI.block), Tier.WOOD.wall, "plankWood");
        mix(new ItemStack(tool), Items.stick, WALL, Items.stick);
        shaped(new ItemStack(Upgrade.DEPTH.item), "IDI", "DCD", "IDI", 'I', "ingotIron", 'D', "gemDiamond", 'C', WALL);
        shaped(new ItemStack(Upgrade.SLOT_EXPANSION.item), " I ", "ICI", " I ", 'I', "ingotIron", 'C', WALL);
        shaped(new ItemStack(Upgrade.LOCK.item), " N ", "NCN", "III", 'N', "nuggetIron", 'I', "ingotIron", 'C', WALL);
        shaped(
            new ItemStack(Upgrade.BUNDLING.item),
            "LSL",
            "SCS",
            "LSL",
            'L',
            Items.leather,
            'S',
            Items.string,
            'C',
            WALL);
        shaped(new ItemStack(Upgrade.VOID.item), " X ", "XCX", " X ", 'X', Blocks.cactus, 'C', WALL);
        shaped(
            new ItemStack(Upgrade.COMPRESSION.item),
            "IPI",
            "PCP",
            "IPI",
            'I',
            "ingotIron",
            'P',
            Blocks.piston,
            'C',
            WALL);
    }

    private static void shaped(ItemStack out, Object... inputs) {
        GameRegistry.addRecipe(new ShapedOreRecipe(out, inputs));
    }

    private static void mix(ItemStack out, Object... inputs) {
        GameRegistry.addRecipe(new ShapelessOreRecipe(out, inputs));
    }
}
