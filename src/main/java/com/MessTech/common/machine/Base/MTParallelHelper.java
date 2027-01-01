package com.MessTech.common.machine.Base;

import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.init.Config;

import gregtech.api.enums.GTValues;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/** Uses GT's setters and fields. ProcessingLogic commits the planned input changes only after startup succeeds. */
public class MTParallelHelper extends ParallelHelper {

    private static final MaxParallelCalculator DEFAULT_LIMIT = MTParallelHelper::maxParallelCalculatedByInputs;
    private static final InputConsumer DEFAULT_CONSUMER = MTParallelHelper::consumeInput;

    private boolean deferred;
    private boolean committed;
    private boolean allowOneBatch = true;
    private boolean oneBatchMode;
    private int hardLimit = Integer.MAX_VALUE;
    private MTRecipeInputs.Plan inputs;
    private SingleRecipeCheck pendingLock;
    private GTRecipe outputRecipe;
    private Function<ItemStack, FluidStack> outputConversion;

    public MTParallelHelper() {
        maxParallelCalculator = DEFAULT_LIMIT;
        inputConsumer = DEFAULT_CONSUMER;
    }

    MTParallelHelper deferConsumption() {
        deferred = true;
        return this;
    }

    /** Applies even to sub-tick, extra batch and one-batch work (e.g. a prepaid wireless limit). */
    public MTParallelHelper setHardLimit(int limit) {
        hardLimit = limit;
        return this;
    }

    /** Fixed-cycle machines cannot extend their duration to pay for additional operations. */
    public MTParallelHelper fixedCycle() {
        allowOneBatch = false;
        enableBatchMode(1);
        return this;
    }

    /** Keep the original recipe for input matching and locking, even when a machine boosts the outputs. */
    public MTParallelHelper setOutputRecipe(GTRecipe outputRecipe) {
        this.outputRecipe = outputRecipe;
        return this;
    }

    public MTParallelHelper setOutputConversion(Function<ItemStack, FluidStack> conversion) {
        outputConversion = conversion;
        return this;
    }

    public boolean isOneBatchMode() {
        return oneBatchMode;
    }

    @Override
    public double getDurationMultiplierDouble() {
        return oneBatchMode ? durationMultiplier : super.getDurationMultiplierDouble();
    }

    @Override
    protected void determineParallel() {
        result = CheckRecipeResultRegistry.NO_RECIPE;
        if (maxParallel <= 0 || hardLimit <= 0) return;
        if (itemInputs == null) itemInputs = GTValues.emptyItemStackArray;
        if (fluidInputs == null) fluidInputs = GTValues.emptyFluidStackArray;
        if (calculator == null) {
            calculator = new MTParallelPower().setEUt(availableEUt)
                .setRecipeEUt(recipe.mEUt)
                .setDuration(recipe.mDuration)
                .setEUtDiscount(eutModifier);
        }

        long unitPower = (long) Math.ceil(recipe.mEUt * eutModifier * calculator.calculateHeatDiscountMultiplier());
        if (unitPower < 0 || unitPower == Long.MAX_VALUE) {
            result = CheckRecipeResultRegistry.POWER_OVERFLOW;
            return;
        }
        if (availableEUt < unitPower) {
            result = CheckRecipeResultRegistry.insufficientPower(unitPower);
            return;
        }

        oneBatchMode = allowOneBatch && Config.machines.ENABLE_ONE_BATCH_CALCULATOR && hasConsumableInputs();
        int lanes;
        if (oneBatchMode) {
            lanes = (Integer.MAX_VALUE - 1) / Math.max(1, recipe.mDuration);
            if (lanes == 0) {
                result = CheckRecipeResultRegistry.DURATION_OVERFLOW;
                return;
            }
        } else {
            lanes = MTParallelPower.parallelLimit(calculator, maxParallel);
            if (unitPower > 0) lanes = (int) Math.min(lanes, availableEUt / unitPower);
        }

        int limit = (int) Math.min(hardLimit, (long) lanes * (batchMode && !oneBatchMode ? batchModifier : 1));
        MTParallelOutputs outputs = new MTParallelOutputs(
            outputRecipe == null ? recipe : outputRecipe,
            machine == null ? Integer.MAX_VALUE : machine.getItemOutputLimit(),
            machine == null ? Integer.MAX_VALUE : machine.getFluidOutputLimit(),
            chanceMultiplier,
            outputConversion);
        limit = outputs.limitParallel(limit);
        if (limit <= 0) return;
        if (protectExcessItem || protectExcessFluid) {
            if (machine == null) throw new IllegalStateException("Void protection requires a machine");
            var protection = outputs.protect(machine, protectExcessItem, protectExcessFluid, limit);
            if (protection.isItemFull() || protection.isFluidFull()) {
                result = protection.isItemFull() ? CheckRecipeResultRegistry.ITEM_OUTPUT_FULL
                    : CheckRecipeResultRegistry.FLUID_OUTPUT_FULL;
                return;
            }
            limit = Math.min(limit, protection.getMaxParallel());
        }

        boolean locking = isRecipeLocked && singleRecipeMachine != null;
        SingleRecipeCheck lock = locking ? singleRecipeMachine.getSingleRecipeCheck() : null;
        int first = availableParallels(lock, Math.min(lanes, limit));
        if (first <= 0) return;
        if (oneBatchMode) {
            calculator.setParallel(first)
                .calculate();
        } else {
            calculator.setCurrentParallel(first)
                .calculate();
        }
        int ticks = calculator.getDuration();
        if (calculator.getConsumption() == Long.MAX_VALUE || calculator.getConsumption() < 0) {
            result = CheckRecipeResultRegistry.POWER_OVERFLOW;
            return;
        }
        if (ticks <= 0 || ticks == Integer.MAX_VALUE || (oneBatchMode && (long) ticks * first >= Integer.MAX_VALUE)) {
            result = CheckRecipeResultRegistry.DURATION_OVERFLOW;
            return;
        }

        int total = first;
        if (batchMode && !oneBatchMode && ticks < MAX_BATCH_MODE_TICK_TIME) {
            long capacity = (long) first * (long) MAX_BATCH_MODE_TICK_TIME / ticks;
            int batchLimit = (int) Math.min(limit, Math.min(capacity, (long) first * batchModifier));
            // No stacks have changed. Recompute the total against the original inventory, never add it twice.
            if (batchLimit > first) total = Math.max(first, availableParallels(lock, batchLimit));
        }
        if (consume) {
            if (inputConsumer == DEFAULT_CONSUMER) {
                inputs = MTRecipeInputs.plan(recipe, lock, total, fluidInputs, itemInputs);
                if (inputs == null) return;
            }
            if (locking && lock == null) {
                RecipeMap<?> map = singleRecipeMachine.getRecipeMap();
                if (map != null) {
                    pendingLock = MTRecipeInputs.createLock(map, recipe, fluidInputs, itemInputs);
                    if (pendingLock == null) return;
                }
            }
        }
        if (calculateOutputs) {
            itemOutputs = customItemOutputCalculation == null ? outputs.items(total)
                : customItemOutputCalculation.apply(total);
            fluidOutputs = customFluidOutputCalculation == null ? outputs.fluids(total)
                : customFluidOutputCalculation.apply(total);
        }

        currentParallel = total;
        durationMultiplier = oneBatchMode ? total : (double) total / first;
        if (!deferred && !commitInputs()) {
            currentParallel = 0;
            return;
        }
        result = CheckRecipeResultRegistry.SUCCESSFUL;
    }

    private int availableParallels(SingleRecipeCheck lock, int limit) {
        if (limit <= 0) return 0;
        if (maxParallelCalculator == DEFAULT_LIMIT || lock != null) {
            return MTRecipeInputs.maxParallel(recipe, lock, limit, fluidInputs, itemInputs);
        }
        return Math.min(limit, (int) maxParallelCalculator.calculate(recipe, limit, fluidInputs, itemInputs));
    }

    boolean inputsValid() {
        return !committed && currentParallel > 0 && (inputs == null || inputs.valid());
    }

    public boolean commitInputs() {
        if (!inputsValid()) return false;
        if (consume) {
            if (inputs != null) {
                if (!inputs.commit()) return false;
            } else {
                inputConsumer.consume(recipe, currentParallel, fluidInputs, itemInputs);
            }
            if (pendingLock != null) singleRecipeMachine.setSingleRecipeCheck(pendingLock);
        }
        committed = true;
        return true;
    }

    private boolean hasConsumableInputs() {
        if (recipe.mInputs != null) {
            for (ItemStack stack : recipe.mInputs) {
                if (stack != null && stack.stackSize > 0) return true;
            }
        }
        if (recipe.mFluidInputs != null) {
            for (FluidStack stack : recipe.mFluidInputs) {
                if (stack != null && stack.amount > 0) return true;
            }
        }
        return false;
    }

    public static double maxParallelCalculatedByInputs(GTRecipe recipe, int limit, FluidStack[] fluids,
        ItemStack... items) {
        return MTRecipeInputs.maxParallel(recipe, limit, fluids, items);
    }

    public static void consumeInput(GTRecipe recipe, int parallel, FluidStack[] fluids, ItemStack... items) {
        if (parallel <= 0) return;
        MTRecipeInputs.Plan plan = MTRecipeInputs.plan(recipe, parallel, fluids, items);
        if (plan == null || !plan.commit()) throw new IllegalStateException("Recipe inputs changed before consumption");
    }
}
