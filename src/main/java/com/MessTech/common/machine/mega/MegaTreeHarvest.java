package com.MessTech.common.machine.mega;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import forestry.api.arboriculture.ITree;
import forestry.api.arboriculture.TreeManager;
import gregtech.api.enums.Mods;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.multi.MTETreeFarm;
import gregtech.common.tileentities.machines.multi.MTETreeFarm.Mode;

/** Read GT's live tree registry, including trees added after GT's own recipe loader. */
final class MegaTreeHarvest {

    private final Map<ItemStack, ItemStack> tools = new IdentityHashMap<>();
    private final List<ItemStack> products = new ArrayList<>(4);
    final int saplings;

    private MegaTreeHarvest(EnumMap<Mode, ItemStack> tree, List<ItemStack> inputs, int count) {
        // TST TreeGrowthSimulatorMode scales each species by up to one stack. This machine selects one species.
        saplings = Math.min(64, count);
        for (Mode mode : Mode.values()) {
            ItemStack product = tree.get(mode);
            if (product == null || product.stackSize <= 0) continue;
            int tool = prepareTool(inputs, mode);
            if (tool <= 0) continue;
            // Top-end tools match TST's 20 / 3 / 8 / 1 split. Keep GT's individual tool specializations.
            int factor = switch (mode) {
                case LOG -> 5 * tool;
                case SAPLING -> Math.min(3, tool);
                case LEAVES -> 2 * tool;
                case FRUIT -> 1;
            };
            products.add(
                GTUtility
                    .copyAmountUnsafe(Math.multiplyExact(product.stackSize, factor * MegaCycle.GROWTH_BATCH), product));
        }
    }

    static MegaTreeHarvest prepare(ItemStack specimen, List<ItemStack> inputs) {
        if (specimen != null) {
            EnumMap<Mode, ItemStack> tree = productsFor(specimen);
            return tree == null ? null : new MegaTreeHarvest(tree, inputs, specimen.stackSize);
        }
        for (ItemStack stack : inputs) {
            EnumMap<Mode, ItemStack> tree = productsFor(stack);
            if (tree != null) return new MegaTreeHarvest(tree, inputs, stack.stackSize);
        }
        return null;
    }

    ItemStack[] outputs() {
        return products.toArray(new ItemStack[0]);
    }

    /** Test wear on private copies. A pocket multitool used in several modes must pay for each successful use. */
    private int prepareTool(List<ItemStack> inputs, Mode mode) {
        for (ItemStack input : inputs) {
            ItemStack tool = tools.getOrDefault(input, input);
            if (tool == null || tool.stackSize <= 0) continue;
            int multiplier = MTETreeFarm.getToolMultiplier(tool, mode);
            if (multiplier <= 0) continue;
            ItemStack worn = tool.copy();
            if (!GTModHandler.damageOrDechargeItem(worn, 1, 32, null)) continue;
            tools.put(input, worn);
            return multiplier;
        }
        return 0;
    }

    void commitTools() {
        tools.forEach((original, worn) -> {
            original.func_150996_a(worn.getItem());
            original.setItemDamage(worn.getItemDamage());
            original.setTagCompound(worn.getTagCompound());
            original.stackSize = worn.stackSize;
        });
    }

    private static EnumMap<Mode, ItemStack> productsFor(ItemStack stack) {
        if (stack == null || stack.stackSize < 1) return null;
        String id = Item.itemRegistry.getNameForObject(stack.getItem());
        if (Mods.Forestry.isModLoaded() && "Forestry:sapling".equals(id)) return forestryProducts(stack);
        return MTETreeFarm.treeProductsMap.get(id + ":" + stack.getItemDamage());
    }

    /** Same height, girth, fertility and yield scaling as MTETreeFarm#getOutputsForForestrySapling. */
    private static EnumMap<Mode, ItemStack> forestryProducts(ItemStack stack) {
        ITree tree = TreeManager.treeRoot.getMember(stack);
        if (tree == null) return null;
        EnumMap<Mode, ItemStack> registered = MTETreeFarm.treeProductsMap.get("Forestry:sapling:" + tree.getIdent());
        if (registered == null) return null;
        EnumMap<Mode, ItemStack> result = new EnumMap<>(Mode.class);
        var genome = tree.getGenome();
        registered.forEach((mode, product) -> {
            if (product == null) return;
            double scale = switch (mode) {
                case LOG -> (1 + Math.max(0, 3 * (genome.getHeight() - 1))) * genome.getGirth();
                case SAPLING -> genome.getFertility() * 10;
                case LEAVES -> 1;
                case FRUIT -> genome.getYield() * 10;
            };
            int count = Math.max(1, (int) (product.stackSize * scale));
            // Preserve the actual genome on offspring, never return the registry's default sapling.
            result.put(mode, GTUtility.copyAmountUnsafe(count, mode == Mode.SAPLING ? stack : product));
        });
        return result;
    }
}
