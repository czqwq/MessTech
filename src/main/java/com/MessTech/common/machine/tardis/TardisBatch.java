package com.MessTech.common.machine.tardis;

import java.math.BigInteger;
import java.util.Objects;
import java.util.function.ToLongFunction;

import net.minecraft.nbt.NBTTagCompound;

import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.common.machine.Base.MTLongMEOutput;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.Materials;
import gregtech.api.util.ParallelHelper;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;
import tectech.recipe.EyeOfHarmonyRecipe;

/** One prepaid batch. Progress and the rolled output balances survive stops, saves and controller pickup. */
final class TardisBatch {

    final TardisCycle cycle;
    final int tier;
    final int successes;
    private final AssemblyResources balances;
    private int elapsed;

    TardisBatch(TardisCycle cycle, int tier, int successes, AssemblyResources balances, int elapsed) {
        if (tier < 0 || tier > 9
            || successes < 0
            || successes > cycle.parallel()
            || elapsed < 0
            || elapsed > cycle.ticks()
            || balances.isEmpty()) throw new IllegalArgumentException("Invalid TARDIS job");
        this.cycle = cycle;
        this.tier = tier;
        this.successes = successes;
        this.balances = balances;
        this.elapsed = elapsed;
    }

    static TardisBatch prepare(EyeOfHarmonyRecipe recipe, TardisCycle cycle) {
        int tier = Math.toIntExact(recipe.getRocketTier());
        int chance = (int) Math.round(recipe.getBaseRecipeSuccessChance() * 10_000);
        int successful = Math
            .toIntExact(ParallelHelper.calculateIntegralChancedOutputMultiplier(chance, cycle.parallel()));
        AssemblyResources outputs = new AssemblyResources();
        if (successful > 0) {
            // The sizes of the GT/Forge identity stacks are not the actual EOH output amounts.
            for (var item : recipe.getOutputItems()) {
                outputs
                    .add(Objects.requireNonNull(AEItemStack.create(item.itemStack)), scale(item.stackSize, successful));
            }
            for (var fluid : recipe.getOutputFluids()) {
                outputs.add(
                    Objects.requireNonNull(AEFluidStack.create(fluid.fluidStack)),
                    scale(fluid.amount, successful));
            }
        }
        long spacetime = TardisCycle.failureSpacetime(chance, tier, cycle.parallel() - successful);
        if (spacetime > 0) {
            outputs.add(Objects.requireNonNull(AEFluidStack.create(Materials.SpaceTime.getMolten(1))), spacetime);
        }
        return new TardisBatch(cycle, tier, successful, outputs, 0);
    }

    static long scale(long amount, int operations) {
        if (amount < 0 || operations < 0) throw new IllegalArgumentException("Negative EOH output");
        return Math.multiplyExact(amount, operations);
    }

    int elapsed() {
        return elapsed;
    }

    boolean complete() {
        return elapsed == cycle.ticks();
    }

    void advance() {
        if (!complete()) elapsed++;
    }

    boolean empty() {
        return balances.isEmpty();
    }

    String describe() {
        return balances.describe();
    }

    boolean deliver(MTEHatchOutputBusME bus, MTEHatchOutputME hatch) {
        return deliver(
            stack -> stack instanceof IAEItemStack item
                ? MTLongMEOutput.insert(bus.getProvider(), item, item.getStackSize())
                : MTLongMEOutput.insert(hatch.getProvider(), (IAEFluidStack) stack, stack.getStackSize()));
    }

    boolean deliver(ToLongFunction<IAEStack<?>> insert) {
        if (!complete()) return false;
        boolean changed = false;
        for (IAEStack<?> stack : balances.stacks()) {
            long offered = stack.getStackSize();
            long accepted = insert.applyAsLong(stack);
            if (accepted < 0 || accepted > offered) throw new IllegalStateException("Invalid ME transfer");
            if (accepted > 0) {
                balances.add(stack, -accepted);
                changed = true;
            }
        }
        return changed;
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("parallel", cycle.parallel());
        tag.setInteger("oc", cycle.overclock());
        tag.setInteger("ticks", cycle.ticks());
        tag.setInteger("savedDuration", cycle.ticks());
        tag.setLong("plasma", cycle.plasma());
        tag.setByteArray(
            "eu",
            cycle.energy()
                .toByteArray());
        tag.setInteger("tier", tier);
        tag.setInteger("success", successes);
        tag.setInteger("elapsed", elapsed);
        tag.setTag("outputs", balances.write());
        return tag;
    }

    static TardisBatch read(NBTTagCompound tag, int gtProgress, int gtDuration) {
        // GT stores the timers at the root, while a stopped or picked-up controller has only the batch clock.
        // Accept edits to either duration. Never restart a completed batch waiting for ME space.
        int ticks = tag.getInteger("ticks");
        int elapsed = tag.getInteger("elapsed");
        int original = tag.hasKey("savedDuration") ? tag.getInteger("savedDuration") : ticks;
        if (gtDuration > 0 && elapsed < original) {
            if (gtDuration != original) ticks = gtDuration;
            elapsed = gtProgress;
        } else if (elapsed == original) {
            ticks = original;
        }
        TardisCycle cycle = new TardisCycle(
            tag.getInteger("parallel"),
            tag.getInteger("oc"),
            ticks,
            tag.getLong("plasma"),
            new BigInteger(tag.getByteArray("eu")));
        return new TardisBatch(
            cycle,
            tag.getInteger("tier"),
            tag.getInteger("success"),
            AssemblyResources.read(tag.getTagList("outputs", 10)),
            Math.min(elapsed, ticks));
    }
}
