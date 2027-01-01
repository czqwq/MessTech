package com.MessTech.common.machine.Base;

import javax.annotation.Nonnull;

import gregtech.api.enums.GTValues;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;

public class MTProcessingLogic extends ProcessingLogic {

    public MTProcessingLogic() {
        setMaxTierSkips(999);
    }

    @Nonnull
    @Override
    public CheckRecipeResult process() {
        SingleRecipeCheck lock = isRecipeLocked && recipeLockableMachine != null
            ? recipeLockableMachine.getSingleRecipeCheck()
            : null;
        if (lock == null) return super.process();

        // GT checks the dual-input cache before the lock, then sums locked stock as int even for a one-run probe.
        // Keep its per-run setup, but only try the locked recipe and use the same matcher as the final debit.
        getCurrentRecipeMap();
        if (maxParallelSupplier != null) maxParallel = maxParallelSupplier.get();
        if (euModSupplier != null) euModifier = euModSupplier.get();
        if (speedBoostSupplier != null) speedBoost = speedBoostSupplier.get();
        inputItems = prepareCatalyst(inputItems == null ? GTValues.emptyItemStackArray : inputItems);
        if (inputFluids == null) inputFluids = GTValues.emptyFluidStackArray;

        GTRecipe recipe = lock.getRecipe();
        if (MTRecipeInputs.maxParallel(recipe, lock, 1, inputFluids, inputItems) == 0) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }
        CheckRecipeResult result = validateRecipe(recipe);
        if (!result.wasSuccessful()) return result;
        ParallelHelper helper = createParallelHelper(recipe);
        OverclockCalculator calculator = createOverclockCalculator(recipe);
        helper.setCalculator(calculator)
            .build();
        return helper.getResult()
            .wasSuccessful() ? applyRecipe(recipe, helper, calculator, result) : helper.getResult();
    }

    @Nonnull
    @Override
    protected ParallelHelper createParallelHelper(@Nonnull GTRecipe recipe) {
        return new MTParallelHelper().deferConsumption()
            .setRecipe(recipe)
            .setItemInputs(inputItems)
            .setFluidInputs(inputFluids)
            .setAvailableEUt(GTUtility.mulSafe(availableVoltage, availableAmperage))
            .setMachine(machine, protectItems, protectFluids)
            .setRecipeLocked(recipeLockableMachine, isRecipeLocked)
            .setMaxParallel(maxParallel)
            .setEUtModifier(euModifier)
            .enableBatchMode(batchSize)
            .setConsumption(true)
            .setOutputCalculation(true);
    }

    @Nonnull
    @Override
    protected OverclockCalculator createOverclockCalculator(@Nonnull GTRecipe recipe) {
        return new MTParallelPower().setRecipeEUt(recipe.mEUt)
            .setAmperage(availableAmperage)
            .setEUt(availableVoltage)
            .setMaxTierSkips(maxTierSkips)
            .setDuration(recipe.mDuration)
            .setDurationModifier(speedBoost)
            .setEUtDiscount(euModifier)
            .setAmperageOC(amperageOC)
            .setDurationDecreasePerOC(overClockTimeReduction)
            .setEUtIncreasePerOC(overClockPowerIncrease);
    }

    /** Perfect OC charges only the work that filled the tick. Ordinary and disabled OC keep GT's price. */
    long recipePower(int recipeEUt, int recipeTicks, OverclockCalculator calculator) {
        long power = calculator.getConsumption();
        if (overClockTimeReduction != overClockPowerIncrease || calculator.getDuration() != 1
            || (calculator.getPerformedOverclocks() == 0 && !MTParallelPower.isSpeedSubTick(calculator))
            || power == Long.MAX_VALUE) return power;

        double basePower = (double) recipeEUt * calculator.getCurrentParallel()
            * euModifier
            * calculator.calculateHeatDiscountMultiplier();
        return Math.min(power, (long) Math.ceil(basePower * (recipeTicks * speedBoost)));
    }

    @Nonnull
    @Override
    protected CheckRecipeResult applyRecipe(@Nonnull GTRecipe recipe, @Nonnull ParallelHelper helper,
        @Nonnull OverclockCalculator calculator, @Nonnull CheckRecipeResult result) {
        if (!(helper instanceof MTParallelHelper mtHelper)) {
            return super.applyRecipe(recipe, helper, calculator, result);
        }

        int first = calculator.getCurrentParallel();
        int total = helper.getCurrentParallel();
        MTParallelPower.Bill bill = MTParallelPower.bill(
            recipePower(recipe.mEUt, recipe.mDuration, calculator),
            calculator.getDuration(),
            first,
            total,
            mtHelper.isOneBatchMode());
        if (bill.eut() == Long.MAX_VALUE) return CheckRecipeResultRegistry.POWER_OVERFLOW;
        // Fixed-cycle machines override calculateDuration and disable both forms of batching.
        double ticks = mtHelper.isOneBatchMode() || total != first ? bill.ticks()
            : calculateDuration(recipe, helper, calculator);
        if (!(ticks > 0 && Math.ceil(ticks) < Integer.MAX_VALUE)) return CheckRecipeResultRegistry.DURATION_OVERFLOW;
        if (!mtHelper.inputsValid()) return CheckRecipeResultRegistry.NO_RECIPE;

        calculatedParallels = total;
        calculatedEut = bill.eut();
        duration = (int) Math.ceil(ticks);
        CheckRecipeResult hookResult = onRecipeStart(recipe);
        CheckRecipeResult committed = hookResult.wasSuccessful() ? commitInputs(mtHelper) : hookResult;
        if (!committed.wasSuccessful()) {
            calculatedParallels = 0;
            calculatedEut = 0;
            duration = 0;
            return committed;
        }

        lastRecipe = recipe.mCanBeBuffered ? recipe : null;
        outputItems = helper.getItemOutputs();
        outputFluids = helper.getFluidOutputs();
        return result;
    }

    /** Wireless machines may prepay immediately before committing this same plan. */
    protected CheckRecipeResult commitInputs(MTParallelHelper helper) {
        return helper.commitInputs() ? CheckRecipeResultRegistry.SUCCESSFUL : CheckRecipeResultRegistry.NO_RECIPE;
    }
}
