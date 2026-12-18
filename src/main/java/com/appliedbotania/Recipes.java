package com.appliedbotania;

import static com.appliedbotania.BotaniaApplie.*;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.ShapedOreRecipe;

import appeng.api.AEApi;
import appeng.api.definitions.IItemDefinition;
import cpw.mods.fml.common.registry.GameRegistry;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.item.ModItems;

/** The original 1.12 recipes, using the 1.7 AE definitions instead of raw part metadata. */
final class Recipes {

    private static ItemStack stack(IItemDefinition definition) {
        return definition.maybeStack(1)
            .get();
    }

    static void register() {
        var definitions = AEApi.instance()
            .definitions();
        var materials = definitions.materials();
        ItemStack glass = stack(
            definitions.blocks()
                .quartzGlass());
        ItemStack casing = stack(materials.emptyStorageCell());
        ItemStack card = stack(materials.advCard());
        ItemStack mana = new ItemStack(ModItems.manaResource, 1, 23);
        if (housing != null) GameRegistry.addShapelessRecipe(new ItemStack(housing), casing);
        for (int i = 0; i < cells.length && components[i] != null; i++) {
            ItemStack part = new ItemStack(components[i]);
            if (i == 0) {
                GameRegistry.addRecipe(
                    new ShapedOreRecipe(
                        part,
                        "aba",
                        "bcb",
                        "aba",
                        'a',
                        mana,
                        'b',
                        "crystalCertusQuartz",
                        'c',
                        stack(materials.logicProcessor())));
            } else {
                GameRegistry.addRecipe(
                    part,
                    "ada",
                    "efe",
                    "aea",
                    'a',
                    mana,
                    'd',
                    stack(materials.calcProcessor()),
                    'e',
                    components[i - 1],
                    'f',
                    glass);
            }
            GameRegistry.addRecipe(
                new ItemStack(cells[i]),
                "qrq",
                "rcr",
                "iii",
                'q',
                glass,
                'r',
                Items.redstone,
                'c',
                part,
                'i',
                Items.iron_ingot);
            GameRegistry.addShapelessRecipe(new ItemStack(cells[i]), casing, part);
            if (housing != null) GameRegistry.addShapelessRecipe(new ItemStack(cells[i]), housing, part);
        }
        GameRegistry.addRecipe(
            new ItemStack(pool),
            "aea",
            "efe",
            "aea",
            'a',
            mana,
            'e',
            stack(materials.fluixPearl()),
            'f',
            new ItemStack(ModBlocks.pool));
        GameRegistry.addShapelessRecipe(new ItemStack(poolCard), card, pool);
        GameRegistry.addShapelessRecipe(new ItemStack(basic), card, ModItems.auraRing);
        GameRegistry.addShapelessRecipe(new ItemStack(advanced), card, ModItems.auraRingGreater);
        GameRegistry.addShapelessRecipe(new ItemStack(advanced), basic, new ItemStack(ModItems.manaResource, 1, 4));
        if (definitions.parts()
            .p2PTunnelME()
            .maybeStack(1)
            .isPresent()) {
            ItemStack tunnel = stack(
                definitions.parts()
                    .p2PTunnelME());
            GameRegistry.addShapelessRecipe(new ItemStack(spark), new ItemStack(ModItems.corporeaSpark), tunnel);
            GameRegistry
                .addShapelessRecipe(new ItemStack(mainSpark), new ItemStack(ModItems.corporeaSpark, 1, 1), tunnel);
        }
    }
}
