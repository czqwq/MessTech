package com.MessTech.common.machine.mega;

import static com.gtnewhorizon.cropsnh.reference.Constants.MAX_SEED_STAT;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.recipe.MTRecipeMaps;
import com.gtnewhorizon.cropsnh.api.ICropCard;
import com.gtnewhorizon.cropsnh.api.ISeedData;
import com.gtnewhorizon.cropsnh.api.ISeedStats;
import com.gtnewhorizon.cropsnh.farming.SeedStats;
import com.gtnewhorizon.cropsnh.farming.registries.CropRegistry;
import com.gtnewhorizon.cropsnh.init.CropsNHFluids;
import com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm;
import com.gtnewhorizon.cropsnh.tileentity.singleblock.MTECropSynthesizer;
import com.gtnewhorizon.cropsnh.tileentity.singleblock.MTESeedGenerator;
import com.gtnewhorizon.cropsnh.utility.CropsNHUtils;

import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTUtility;

/** The two circuits deliberately have different sources: the bus is consumable, the controller never is. */
public final class MegaSeedBreeding {

    static final int IMPROVE = 1;
    static final int COPY = 2;
    static final int WATER = 1000;

    private MegaSeedBreeding() {}

    static CheckRecipeResult process(MTFTLCultivationCenter machine, long power, int limit) {
        List<ItemStack> inputs = machine.getStoredInputs();
        int program = 0;
        for (ItemStack stack : inputs) {
            if (!GTUtility.isAnyIntegratedCircuit(stack)) continue;
            int number = stack.getItemDamage();
            if (number != IMPROVE && number != COPY) continue;
            if (program != 0 && program != number) return SimpleCheckRecipeResult.ofFailure("mt_mega_circuit");
            program = number;
        }
        if (program == 0) return SimpleCheckRecipeResult.ofFailure("mt_mega_circuit");
        boolean copy = program == COPY;
        ISeedData seed = null;
        if (copy) {
            seed = CropsNHUtils.getSeedData(machine.getControllerSlot(), true, false);
        } else {
            for (ItemStack stack : inputs) {
                if (stack == machine.getControllerSlot() || stack == null || stack.stackSize < 1) continue;
                seed = CropsNHUtils.getSeedData(stack, true, false);
                if (seed != null) break;
            }
        }
        if (seed == null || seed.getStack().stackSize < 1) {
            return SimpleCheckRecipeResult.ofFailure(copy ? "mt_mega_template" : "mt_mega_bus_seed");
        }

        ItemStack source = seed.getStack();
        ItemStack result = copy ? source : perfectSeed(seed.getCrop());
        int cost = copy ? fertilizer(seed.getStats()) : uu(seed.getCrop());
        if (!copy) limit = Math.min(limit, source.stackSize);
        List<FluidStack> fluids = machine.getStoredFluids();
        CheckRecipeResult failure = CheckRecipeResultRegistry.NO_RECIPE;
        for (MegaCycle cycle = MegaCycle.plants(power, limit); cycle
            != null; cycle = MegaCycle.plants(power, cycle.parallel - 1)) {
            MegaCropFluids plan = new MegaCropFluids(fluids);
            if (copy) {
                if (!plan.litres(FluidRegistry.WATER, (long) WATER * cycle.parallel)) {
                    failure = MTEIndustrialFarm.NOT_ENOUGH_WATER;
                    continue;
                }
                if (!plan.litres(CropsNHFluids.enrichedFertilizer, (long) cost * cycle.parallel)) {
                    failure = MTEIndustrialFarm.NOT_ENOUGH_Enriched_FERTILIZER;
                    continue;
                }
            } else if (!plan.litres(Materials.UUMatter.mFluid, (long) cost * cycle.parallel)) {
                failure = SimpleCheckRecipeResult.ofFailure("mt_mega_uu");
                continue;
            }

            // In copy mode this preserves every tag, including custom names and the analyzed flag.
            ItemStack[] outputs = { GTUtility.copyAmountUnsafe(cycle.parallel, result) };
            if (!MegaOutput.fits(machine, outputs)) {
                failure = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
                continue;
            }
            plan.commit();
            if (!copy) source.stackSize -= cycle.parallel;
            return machine.startHarvest(cycle, outputs);
        }
        return failure;
    }

    private static ItemStack perfectSeed(ICropCard crop) {
        return crop.getSeedItem(new SeedStats(MAX_SEED_STAT, MAX_SEED_STAT, MAX_SEED_STAT, true));
    }

    private static int uu(ICropCard crop) {
        return MTECropSynthesizer.getFluidAmount(crop, MAX_SEED_STAT, MAX_SEED_STAT, MAX_SEED_STAT);
    }

    private static int fertilizer(ISeedStats stats) {
        return MTESeedGenerator.getFluidAmount(stats.getGrowth(), stats.getGain(), stats.getResistance(), 1F);
    }

    /** NEI shows the real cost for each crop, and a max-stat example for the variable-cost copy recipe. */
    public static void registerNEIRecipes() {
        for (ICropCard crop : CropRegistry.instance.getAllInRegistrationOrder()) {
            if (crop.hideFromNEI()) continue;
            ItemStack perfect = perfectSeed(crop);
            GTValues.RA.stdBuilder()
                .itemInputs(crop.getSeedItem(SeedStats.DEFAULT_ANALYZED))
                .circuit(IMPROVE)
                .fluidInputs(Materials.UUMatter.getFluid(uu(crop)))
                .itemOutputs(perfect.copy())
                .duration(MegaCycle.TICKS)
                .eut(MegaCycle.PLANT_EUT)
                .fake()
                .ignoreCollision()
                .addTo(MTRecipeMaps.seedBreedingRecipes);
            GTValues.RA.stdBuilder()
                .itemInputs(GTUtility.copyAmount(0, perfect))
                .circuit(COPY)
                .fluidInputs(
                    new FluidStack(FluidRegistry.WATER, WATER),
                    new FluidStack(CropsNHFluids.enrichedFertilizer, fertilizer(SeedStats.getStatsFromStack(perfect))))
                .itemOutputs(perfect.copy())
                .duration(MegaCycle.TICKS)
                .eut(MegaCycle.PLANT_EUT)
                .fake()
                .ignoreCollision()
                .addTo(MTRecipeMaps.seedBreedingRecipes);
        }
    }
}
