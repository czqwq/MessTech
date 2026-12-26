package com.MessTech.common.machine.mega;

import static com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm.CHECK_RECIPE_RESULT_CANNOT_GROW;
import static com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm.CHECK_RECIPE_RESULT_SEED_BED_TIER_TOO_LOW;
import static com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm.CHECK_RECIPE_RESULT_SUB_SOIL_NOT_FOUND;
import static com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm.CYCLE_TICK_RATE_SCALAR;
import static com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm.NOT_ENOUGH_WATER;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.FluidStack;

import com.gtnewhorizon.cropsnh.api.ICropCard;
import com.gtnewhorizon.cropsnh.api.IGrowthRequirement;
import com.gtnewhorizon.cropsnh.api.IMachineGrowthRequirement;
import com.gtnewhorizon.cropsnh.api.ISeedData;
import com.gtnewhorizon.cropsnh.farming.registries.FertilizerRegistry;
import com.gtnewhorizon.cropsnh.farming.registries.HydrationRegistry;
import com.gtnewhorizon.cropsnh.farming.requirements.SubSoilRequirement;
import com.gtnewhorizon.cropsnh.tileentity.TileEntityCropSticks;
import com.gtnewhorizon.cropsnh.tileentity.multi.MTEIndustrialFarm;
import com.gtnewhorizon.cropsnh.utility.CropsNHUtils;
import com.gtnewhorizon.cropsnh.utility.IFDropTable;

import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTUtility;

/** Only loaded when CropsNH is available. The sample and its subsoil stay in their real slots. */
final class MegaIndustrialFarm {

    // One TST 0.8.0 ArtificialGreenHouseMode operation advances 40 industrial farm cycles per seed.
    private static final int CYCLES = 40;
    private static final int FERTILIZED_NUTRIENTS = 220;
    private static final String REMAINDERS = "mtFarmRemainders";
    private IFDropTable remainders = new IFDropTable();

    void load(NBTTagCompound tag) {
        remainders = new IFDropTable(tag, REMAINDERS);
    }

    void save(NBTTagCompound tag) {
        tag.setTag(REMAINDERS, remainders.save());
    }

    CheckRecipeResult process(MTFTLCultivationCenter machine, long power, int limit) {
        List<ItemStack> inputs = machine.getStoredInputs();
        ItemStack sample = machine.getControllerSlot();
        ISeedData seed = CropsNHUtils.getSeedData(sample, false, true);
        if (sample == null) {
            for (ItemStack stack : inputs) {
                seed = CropsNHUtils.getSeedData(stack, false, true);
                if (seed != null) break;
            }
        }
        if (seed == null) return SimpleCheckRecipeResult.ofFailure("mt_mega_seed");
        ICropCard crop = seed.getCrop();
        if (crop.getMinSeedBedTier() > machine.getEnergyHatchTier()) return CHECK_RECIPE_RESULT_SEED_BED_TIER_TOO_LOW;
        ItemStack[] catalysts = inputs.toArray(new ItemStack[0]);
        for (IGrowthRequirement requirement : crop.getGrowthRequirements()) {
            if (requirement instanceof IMachineGrowthRequirement condition
                && !condition.canGrow(seed, machine.getBaseMetaTileEntity(), catalysts)) {
                return requirement instanceof SubSoilRequirement ? CHECK_RECIPE_RESULT_SUB_SOIL_NOT_FOUND
                    : CHECK_RECIPE_RESULT_CANNOT_GROW;
            }
        }

        int count = Math.min(64, seed.getStack().stackSize);
        if (count < 1 || crop.getDropTable()
            .isEmpty()) return CHECK_RECIPE_RESULT_CANNOT_GROW;
        List<FluidStack> fluids = machine.getStoredFluids();
        CheckRecipeResult failure = NOT_ENOUGH_WATER;
        // Only lower the number of simultaneous harvests. Keep every affordable time overclock.
        for (MegaCycle cycle = MegaCycle.plants(power, limit); cycle
            != null; cycle = MegaCycle.plants(power, cycle.parallel - 1)) {
            long work = (long) count * CYCLES * MegaCycle.GROWTH_BATCH * cycle.parallel;
            long potency = (long) Math.ceil(work * CYCLE_TICK_RATE_SCALAR);
            MegaCropFluids plan = new MegaCropFluids(fluids);
            if (!plan.potency(potency, HydrationRegistry.instance::getPotency)) continue;
            boolean fertilized = plan.potency(potency, FertilizerRegistry.instance::getPotency);
            double progress = harvests(seed, work, fertilized);
            if (progress <= 0) {
                failure = CHECK_RECIPE_RESULT_CANNOT_GROW;
                continue;
            }
            IFDropTable next = new IFDropTable();
            remainders.addTo(next);
            addDrops(next, seed, progress);
            ItemStack[] items = collect(next);
            if (items == null) {
                failure = CheckRecipeResultRegistry.POWER_OVERFLOW;
                continue;
            }
            if (!MegaOutput.fits(machine, items)) {
                failure = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
                continue;
            }

            plan.commit();
            remainders = next;
            return machine.startHarvest(cycle, items);
        }
        return failure;
    }

    private static double harvests(ISeedData seed, long work, boolean fertilized) {
        ICropCard crop = seed.getCrop();
        int nutrients = fertilized ? FERTILIZED_NUTRIENTS
            : TileEntityCropSticks.getNutrientsPerCycle(
                crop.getLikedBiomeTags()
                    .size(),
                1.0F,
                MTEIndustrialFarm.SIMULATED_CAN_SEE_SKY,
                MTEIndustrialFarm.SIMULATED_WATER_STORAGE,
                MTEIndustrialFarm.SIMULATED_FERTILIZER_STORAGE_WHEN_FERTILIZER_NOT_PROVIDED);
        int rate = TileEntityCropSticks.getGrowthRate(
            nutrients,
            crop.getTier(),
            seed.getStats()
                .getGrowth());
        if (rate <= 0 || crop.getGrowthDuration() <= 0) return 0;
        double growthTicks = Math.ceil((double) crop.getGrowthDuration() / rate);
        return CYCLE_TICK_RATE_SCALAR * work / growthTicks;
    }

    private static void addDrops(IFDropTable table, ISeedData seed, double harvests) {
        int gain = seed.getStats()
            .getGain();
        double increase = TileEntityCropSticks.getAvgDropCountIncrease(gain);
        double rounds = TileEntityCropSticks.getAvgDropRounds(seed.getCrop(), gain);
        seed.getCrop()
            .getDropTable()
            .forEach((stack, chance) -> {
                double amount = (stack.stackSize + increase) * (chance / 10_000d) * rounds * harvests;
                if (amount > 0) table.addDrop(stack, amount);
            });
    }

    /** Only the trial table is modified. An oversized result retries at a smaller parallel instead of truncating. */
    private static ItemStack[] collect(IFDropTable trial) {
        List<ItemStack> outputs = new ArrayList<>();
        for (Map.Entry<ItemStack, Double> drop : trial.entrySet()) {
            double amount = drop.getValue();
            if (!Double.isFinite(amount) || amount >= Integer.MAX_VALUE + 1.0) return null;
            if (amount < 1) continue;
            outputs.add(GTUtility.copyAmountUnsafe((int) amount, drop.getKey()));
            drop.setValue(amount - (int) amount);
        }
        trial.entrySet()
            .removeIf(entry -> entry.getValue() <= 0);
        return outputs.toArray(new ItemStack[0]);
    }
}
