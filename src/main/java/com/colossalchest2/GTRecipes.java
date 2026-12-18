package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;
import static gregtech.api.recipe.RecipeMaps.assemblerRecipes;
import static gregtech.api.util.GTRecipeBuilder.SECONDS;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.TierEU;
import gregtech.api.objects.OreDictItemStack;
import gregtech.api.util.GTModHandler;

final class GTRecipes {

    private GTRecipes() {}

    static void register() {
        // NHCore's ScriptIronChests fasteners and plates, with each wall built on the preceding tier.
        tier(Tier.WOOD, "logWood", "plankWood", "screwIron", TierEU.RECIPE_ULV, 4);
        tier(Tier.COPPER, new ItemStack(Tier.WOOD.wall), "plateDoubleCopper", "screwCopper", TierEU.RECIPE_ULV, 5);
        tier(Tier.IRON, new ItemStack(Tier.COPPER.wall), "plateDoubleIron", "screwIron", TierEU.RECIPE_LV, 8);
        tier(Tier.GOLD, new ItemStack(Tier.IRON.wall), "plateDoubleGold", "screwGold", TierEU.RECIPE_MV, 12);
        tier(Tier.DIAMOND, new ItemStack(Tier.GOLD.wall), "plateDiamond", "screwDiamond", TierEU.RECIPE_MV, 15);
        tier(
            Tier.OBSIDIAN,
            new ItemStack(Tier.DIAMOND.wall),
            "plateDenseObsidian",
            "screwDiamond",
            TierEU.RECIPE_HV,
            20);
        tier(
            Tier.NETHERITE,
            new ItemStack(Tier.OBSIDIAN.wall),
            "plateNetherite",
            "screwNetherite",
            TierEU.RECIPE_LuV,
            25);

        fitting(
            new ItemStack(Part.INTERFACE.block),
            WALL,
            "plateSteel",
            ItemList.Conveyor_Module_LV.get(1),
            new ItemStack(Blocks.hopper),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Part.VOID.block),
            new ItemStack(Part.INTERFACE.block),
            "plateObsidian",
            ItemList.Component_Filter.get(1),
            new ItemStack(Blocks.cactus),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Part.DISPLAY.block),
            WALL,
            "plateGlass",
            ItemList.Cover_Screen.get(1),
            new ItemStack(Items.item_frame),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Part.REDSTONE.block),
            WALL,
            "plateCopper",
            ItemList.Sensor_LV.get(1),
            new ItemStack(Items.comparator),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Part.MAGNET.block),
            WALL,
            "stickSteelMagnetic",
            ItemList.Electric_Motor_LV.get(1),
            new ItemStack(Items.ender_pearl),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Part.MINI.block),
            new ItemStack(Tier.WOOD.wall),
            "plankWood",
            "stickWood",
            "ringIron",
            TierEU.RECIPE_ULV);
        fitting(new ItemStack(tool), WALL, "stickSteel", "plateSteel", "ringSteel", TierEU.RECIPE_LV);

        fitting(
            new ItemStack(Upgrade.DEPTH.item),
            WALL,
            "plateDiamond",
            "circuitGood",
            ItemList.Electric_Piston_MV.get(1),
            TierEU.RECIPE_MV);
        fitting(
            new ItemStack(Upgrade.SLOT_EXPANSION.item),
            WALL,
            "plateDoubleIron",
            "circuitBasic",
            new ItemStack(Blocks.chest),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Upgrade.LOCK.item),
            WALL,
            "plateSteel",
            "ringSteel",
            new ItemStack(Blocks.tripwire_hook),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Upgrade.BUNDLING.item),
            WALL,
            "ringIron",
            new ItemStack(Items.leather),
            new ItemStack(Items.string),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Upgrade.VOID.item),
            WALL,
            "plateObsidian",
            ItemList.Component_Filter.get(1),
            new ItemStack(Blocks.cactus),
            TierEU.RECIPE_LV);
        fitting(
            new ItemStack(Upgrade.COMPRESSION.item),
            WALL,
            "plateSteel",
            "circuitBasic",
            ItemList.Electric_Piston_LV.get(1),
            TierEU.RECIPE_LV);
    }

    private static void tier(Tier tier, Object base, String plate, String screw, long eut, int seconds) {
        String tools = tier == Tier.WOOD ? "sPd" : "hPd";
        ItemStack wall = new ItemStack(tier.wall);
        shaped(wall, "SPS", "PBP", tools, 'S', screw, 'P', plate, 'B', base);
        assemble(wall, 1, eut, seconds, base, new OreDictItemStack(plate, 3));

        // Cores can carry inventories. Only consume a plain wall and a vanilla chest.
        ItemStack core = new ItemStack(tier.core);
        ItemStack chest = new ItemStack(Blocks.chest);
        shaped(core, "SWS", "PCP", tools, 'S', screw, 'W', wall, 'P', plate, 'C', chest);
        assemble(core, 2, eut, seconds, wall, chest, new OreDictItemStack(plate, 2));
    }

    private static void fitting(ItemStack out, Object base, String sides, Object top, Object bottom, long eut) {
        shaped(out, "STS", "PBP", "hFd", 'S', "screwSteel", 'T', top, 'P', sides, 'B', base, 'F', bottom);
        assemble(out, 3, eut, 10, base, new OreDictItemStack(sides, 2), top, bottom);
    }

    private static void shaped(ItemStack out, Object... recipe) {
        GTModHandler.addCraftingRecipe(out, GTModHandler.RecipeBits.DO_NOT_CHECK_FOR_COLLISIONS, recipe);
    }

    private static void assemble(ItemStack out, int circuit, long eut, int seconds, Object... inputs) {
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] instanceof String ore) inputs[i] = new OreDictItemStack(ore, 1);
        }
        GTValues.RA.stdBuilder()
            .itemInputs(inputs)
            .circuit(circuit)
            .itemOutputs(out)
            .duration(seconds * SECONDS)
            .eut(eut)
            .addTo(assemblerRecipes);
    }
}
