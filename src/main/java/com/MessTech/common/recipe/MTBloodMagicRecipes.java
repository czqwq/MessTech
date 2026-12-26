package com.MessTech.common.recipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import net.minecraft.block.Block;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;

import com.MessTech.common.material.MTChaosMatter;
import com.MessTech.init.MessTech;

import WayofTime.alchemicalWizardry.common.summoning.meteor.Meteor;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorComponent;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorRegistry;
import bartworks.system.material.Werkstoff;
import cpw.mods.fml.common.registry.GameData;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.interfaces.IOreMaterial;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.common.ores.BWOreAdapter;
import gregtech.common.ores.GTOreAdapter;
import gregtech.common.ores.IOreAdapter;
import gregtech.common.ores.OreInfo;
import gtPlusPlus.core.block.base.BlockBaseOre;

/** Falling Tower focus registered after Blood Magic loads its configs and GT5U finishes creating ore blocks. */
public final class MTBloodMagicRecipes {

    private static Meteor chaosMeteor;

    private MTBloodMagicRecipes() {}

    public static Meteor getChaosMeteor() {
        return chaosMeteor;
    }

    public static void register() {
        if (chaosMeteor != null) return;
        Materials material = MTChaosMatter.getMaterial();
        ItemStack gear = material == null ? null : GTOreDictUnificator.get(OrePrefixes.gearGt, material, 1);
        if (gear == null || gear.getItem() == null) {
            MessTech.MT_LOG.warn("Skipping Chaos Matter meteor because gearGtChaosMatter is unavailable");
            return;
        }
        if (MeteorRegistry.isValidMeteorFocusItem(gear)) {
            MessTech.MT_LOG.warn("Another Falling Tower recipe already uses gearGtChaosMatter");
            return;
        }

        Map<String, ItemStack> ores = collectOres();
        if (ores.isEmpty()) {
            MessTech.MT_LOG.warn("Skipping Chaos Matter meteor because no GT5U ores were registered");
            return;
        }

        Meteor meteor = createMeteor(gear, ores.values());
        MeteorRegistry.registerMeteor(meteor);
        chaosMeteor = meteor;
        MessTech.MT_LOG.info(
            "Chaos Matter meteor registered with {} GT5U ores, radius {}, {}% filler and {} LP",
            meteor.ores.size(),
            meteor.radius,
            meteor.fillerChance,
            meteor.cost);
        MessTech.MT_LOG.debug("Chaos Matter meteor ores: {}", ores.keySet());
    }

    static Meteor createMeteor(ItemStack gear, Collection<ItemStack> ores) {
        List<MeteorComponent> components = new ArrayList<>(ores.size());
        for (ItemStack stack : ores) {
            components.add(new MeteorComponent(stack, 1));
        }
        MTMeteorSize size = MTMeteorSize.forOres(components.size());
        Meteor meteor = new Meteor(gear, size.radius(), Integer.MAX_VALUE, 0, components, null);
        // The constructor only accepts whole percentages. The actual field and impact calculation use floats.
        meteor.fillerChance = size.fillerChance();
        return meteor;
    }

    /** Blood Magic's NEI texture has nine columns and seven rows. Reserve the last row for the filler. */
    public static List<Meteor> displayPages(Meteor full) {
        final int perPage = 9 * 6;
        List<Meteor> pages = new ArrayList<>();
        for (int first = 0; first < full.ores.size(); first += perPage) {
            int end = Math.min(first + perPage, full.ores.size());
            Meteor page = new Meteor(
                full.focusItem,
                full.radius,
                full.cost,
                0,
                full.ores.subList(first, end),
                end == full.ores.size() ? full.filler : Collections.emptyList());
            page.fillerChance = full.fillerChance;
            pages.add(page);
        }
        return pages;
    }

    private static Map<String, ItemStack> collectOres() {
        // One normal-sized block per material. Neither the creative tab nor worldgen lists include every ore.
        Map<String, ItemStack> ores = new TreeMap<>();
        for (Materials material : GregTechAPI.sGeneratedMaterials) {
            addOre(ores, material, GTOreAdapter.INSTANCE);
        }
        for (Werkstoff material : Werkstoff.werkstoffHashSet) {
            addOre(ores, material, BWOreAdapter.INSTANCE);
        }
        // GT++ has one block per ore. Its material lookup can fall back to stone or another mod's ore dictionary entry.
        for (Block block : GameData.getBlockRegistry()
            .typeSafeIterable()) {
            if (block instanceof BlockBaseOre ore) {
                ItemStack stack = new ItemStack(ore);
                if (stack.getItem() instanceof ItemBlock) {
                    ores.putIfAbsent(
                        ore.getMaterialEx()
                            .getInternalName(),
                        stack);
                }
            }
        }
        return ores;
    }

    private static <T extends IOreMaterial> void addOre(Map<String, ItemStack> ores, T material,
        IOreAdapter<T> adapter) {
        if (material == null) return;
        try (OreInfo<T> info = OreInfo.getNewInfo()) {
            info.material = material;
            // GT5U's ice ores need a valid ice host instead of the default stone.
            info.stoneType = material.getValidStones()
                .get(0);
            if (!adapter.supports(info)) return;
            ItemStack stack = adapter.getStack(info, 1);
            if (stack != null && stack.getItem() instanceof ItemBlock) {
                ores.putIfAbsent(material.getInternalName(), stack);
            }
        }
    }
}
