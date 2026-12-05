package com.MessTech.common.recipe;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.TierEU;
import gregtech.api.util.GTUtility;
import tectech.loader.recipe.Godforge;

/**
 * 把神锻奇异模块的两个独立池转换成 AIC 配方（不是全部已注册等离子）：
 * <ul>
 * <li>磁物质池：{@code exoticModuleMagmatterItemMap} 的全部粉状指示物 → 等离子 129600 L，
 * 再加时间/空间流体各 100000 L，输出 59600 L 磁物质（电路板 1）；</li>
 * <li>夸克胶子池：{@code exoticModulePlasmaItemMap} 的粉 → 等离子 129600 L，
 * {@code exoticModulePlasmaFluidMap} 的流体 → 等离子 100000 L，输出 50000 L 简并态（电路板 2）。</li>
 * </ul>
 */
public final class AICExoticRecipes {

    private static final int DUST_PLASMA = 129600;
    private static final int FLUID_PLASMA = 100000;

    private AICExoticRecipes() {}

    public static void load() {
        final List<FluidStack> magmatter = new ArrayList<>();
        final List<FluidStack> quark = new ArrayList<>();
        addItemPlasmas(magmatter, Godforge.exoticModuleMagmatterItemMap.keySet());
        addItemPlasmas(quark, Godforge.exoticModulePlasmaItemMap.keySet());
        addFluidPlasmas(quark, Godforge.exoticModulePlasmaFluidMap.keySet());

        // 时间 / 空间（放大化空间）流体：磁物质池必有
        addUnique(magmatter, Materials.Time.getMolten(100000));
        addUnique(magmatter, Materials.Space.getMolten(100000));

        if (!magmatter.isEmpty()) {
            GTValues.RA.stdBuilder()
                .itemInputs(GTUtility.getIntegratedCircuit(1))
                .fluidInputs(magmatter.toArray(new FluidStack[0]))
                .fluidOutputs(Materials.MagMatter.getMolten(59600))
                .duration(20)
                .eut(TierEU.RECIPE_MAX)
                .addTo(MTRecipeMaps.aicExoticModuleRecipes);
        }
        if (!quark.isEmpty()) {
            GTValues.RA.stdBuilder()
                .itemInputs(GTUtility.getIntegratedCircuit(2))
                .fluidInputs(quark.toArray(new FluidStack[0]))
                .fluidOutputs(Materials.QuarkGluonPlasma.getFluid(50000))
                .duration(20)
                .eut(TierEU.RECIPE_MAX)
                .addTo(MTRecipeMaps.aicExoticModuleRecipes);
        }
    }

    private static void addItemPlasmas(List<FluidStack> out, Set<ItemStack> items) {
        final Set<String> seen = new HashSet<>();
        for (ItemStack stack : items) {
            if (stack == null) continue;
            for (int oreId : OreDictionary.getOreIDs(stack)) {
                final String ore = OreDictionary.getOreName(oreId);
                if (!ore.startsWith("dust")) continue;
                final FluidStack plasma = FluidRegistry.getFluidStack(
                    "plasma." + ore.substring(4)
                        .toLowerCase(),
                    DUST_PLASMA);
                if (plasma != null && seen.add(
                    plasma.getFluid()
                        .getName())) {
                    out.add(plasma);
                    break;
                }
            }
        }
    }

    private static void addFluidPlasmas(List<FluidStack> out, Set<FluidStack> fluids) {
        final Set<String> seen = new HashSet<>();
        for (FluidStack stack : fluids) {
            if (stack == null) continue;
            final String[] name = stack.getUnlocalizedName()
                .split("\\.");
            final FluidStack plasma = FluidRegistry.getFluidStack("plasma." + name[name.length - 1], FLUID_PLASMA);
            if (plasma != null && seen.add(
                plasma.getFluid()
                    .getName())) {
                out.add(plasma);
            }
        }
    }

    private static void addUnique(List<FluidStack> list, FluidStack stack) {
        if (stack == null || stack.getFluid() == null) return;
        for (FluidStack existing : list) {
            if (existing.getFluid() == stack.getFluid()) return;
        }
        list.add(stack);
    }
}
