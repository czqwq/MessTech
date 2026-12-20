package com.MessTech.common.machine;

import static com.MessTech.common.machine.MTOmegaHadronCollider.MAX_PARALLEL;
import static com.MessTech.common.machine.MTOmegaHadronCollider.THREADS;
import static gregtech.api.recipe.RecipeMaps.BEAMCRAFTER_METADATA;
import static gregtech.api.recipe.RecipeMaps.beamcrafterRecipes;
import static gregtech.api.recipe.check.CheckRecipeResultRegistry.NO_RECIPE;
import static gregtech.api.recipe.check.CheckRecipeResultRegistry.SUCCESSFUL;
import static gregtech.api.util.GTUtility.filterValidMTEs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import appeng.api.networking.IGrid;
import appeng.me.GridAccessException;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchInputDebug;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.ParallelHelper;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.loaders.postload.recipes.beamcrafter.BeamCrafterMetadata;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSolidifier;

/** Material side of the four Beam Crafter workers. The controller owns particle allocation and progress. */
public abstract class OmegaCraftingBase extends OmegaStructureBase {

    private Inputs inputs;

    protected OmegaCraftingBase(int id, String name, String regional) {
        super(id, name, regional);
    }

    protected OmegaCraftingBase(String name) {
        super(name);
    }

    public abstract int getParallelLimit(int index);

    public abstract int getParticleStock(int id);

    public abstract long getParticleDemand(int id);

    protected abstract void startBeamTask(WorkThread thread, BeamCrafterMetadata meta, int parallel, long eut,
        ItemStack[] items, FluidStack[] fluids);

    @Override
    protected void setHatchRecipeMap(MTEHatchInput hatch) {
        // The beam crafter map does not include the two accelerator booster fluids.
        hatch.mRecipeMap = null;
    }

    @Override
    public void endRecipeProcessing() {
        inputs = null;
        super.endRecipeProcessing();
    }

    /** ME hatches expose live stack references only for this checkRecipe window. */
    private Inputs inputs(FluidStack booster) {
        if (inputs == null) inputs = new Inputs(booster);
        return inputs;
    }

    /** A booster may span tanks, but a short supply must leave every tank untouched. */
    protected boolean consumeOmegaBooster(FluidStack cost) {
        if (cost == null || cost.amount <= 0) return true;
        FluidStack[] tanks = inputs(cost).fluidsFor(-1, true);
        long available = 0;
        for (FluidStack tank : tanks) {
            if (cost.isFluidEqual(tank)) available += tank.amount;
        }
        if (available < cost.amount) return false;
        int remaining = cost.amount;
        for (FluidStack tank : tanks) {
            if (!cost.isFluidEqual(tank)) continue;
            int taken = Math.min(remaining, tank.amount);
            tank.amount -= taken;
            remaining -= taken;
            if (remaining == 0) break;
        }
        return true;
    }

    @Override
    protected int getMaxNewTasksPerThread(WorkThread thread) {
        return 1;
    }

    @Override
    protected @NotNull CheckRecipeResult checkAndStartThread(IGregTechTileEntity base, WorkThread thread) {
        int index = thread.getCircuitNumber() - 1;
        if (!mMachine || thread.isActive() || index < 0 || index >= THREADS) return NO_RECIPE;
        int limit = Math.min(MAX_PARALLEL, getParallelLimit(index));
        if (limit <= 0) return NO_RECIPE;
        // Match MTEBeamCrafter's per-recipe power check. Actual consumption is handled by GT each tick.
        long budget = getMaxInputEu();

        // As in GT, a crafting pattern is a separate inventory. Never supplement a pattern with unrelated inputs.
        for (IDualInputHatch hatch : mDualInputHatches) {
            if (!(hatch instanceof MetaTileEntity tile) || !tile.isValid()) continue;
            int color = tile.getColor();
            if (color != -1 && color % THREADS != index) continue;
            ItemStack[] shared = hatch.getSharedItems();
            for (var it = hatch.inventories(); it.hasNext();) {
                IDualInputInventory slot = it.next();
                if (slot == null || slot.isEmpty()) continue;
                List<ItemStack> items = new ArrayList<>();
                ItemStack[] stored = slot.getItemInputs();
                if (shared != null) Collections.addAll(items, shared);
                if (stored != null) Collections.addAll(items, stored);
                FluidStack[] fluids = slot.getFluidInputs();
                if (tryRecipe(thread, limit, budget, items, fluids == null ? new FluidStack[0] : liveFluids(fluids))) {
                    return SUCCESSFUL;
                }
            }
        }

        // GT dye IDs 0/1/2/3 (black/red/green/brown) select workers 1/2/3/4. Unpainted inputs are shared.
        Inputs window = inputs(null);
        window.indexBusses();
        for (int color = index; color < 16; color += THREADS) {
            if ((window.colors & (1 << color)) == 0) continue;
            if (window.tryGroup(thread, limit, budget, color)) return SUCCESSFUL;
        }
        return window.tryGroup(thread, limit, budget, -1) ? SUCCESSFUL : NO_RECIPE;
    }

    private static FluidStack[] liveFluids(FluidStack[] offered) {
        Set<FluidStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        return Arrays.stream(offered)
            .filter(stack -> stack != null && stack.amount > 0 && seen.add(stack))
            .toArray(FluidStack[]::new);
    }

    private boolean tryRecipe(WorkThread thread, int limit, long budget, List<ItemStack> offeredItems,
        FluidStack[] offeredFluids) {
        Set<ItemStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ItemStack[] items = offeredItems.stream()
            .filter(s -> s != null && (s.stackSize > 0 || GTUtility.isAnyIntegratedCircuit(s)) && seen.add(s))
            .toArray(ItemStack[]::new);
        if (items.length == 0 && offeredFluids.length == 0) return false;
        GTRecipe recipe = beamcrafterRecipes.findRecipeQuery()
            .items(items)
            .fluids(offeredFluids)
            .filter(
                candidate -> candidate.mEnabled && !candidate.mFakeRecipe
                    && candidate.mEUt >= 0
                    && candidate.mEUt <= budget
                    && candidate.getMetadata(BEAMCRAFTER_METADATA) != null
                    && candidate.isRecipeInputEqual(false, false, matchingFluids(candidate, offeredFluids), items))
            .find();
        if (recipe == null) return false;
        BeamCrafterMetadata meta = recipe.getMetadata(BEAMCRAFTER_METADATA);
        if (meta == null || meta.amount_A <= 0 || meta.amount_B <= 0) return false;
        FluidStack[] fluids = matchingFluids(recipe, offeredFluids);
        int materialLimit = (int) recipe.maxParallelCalculatedByInputs(limit, fluids, items);
        // MTEBeamCrafter permits one waiting recipe even with empty particle buffers. Reserve demand for older
        // workers when sizing the batch, including any workers started earlier in this same scheduling pass.
        long particleLimit = meta.particleID_A == meta.particleID_B
            ? available(meta.particleID_A) / ((long) meta.amount_A + meta.amount_B)
            : Math.min(available(meta.particleID_A) / meta.amount_A, available(meta.particleID_B) / meta.amount_B);
        int parallel = (int) Math.min(materialLimit, Math.max(1L, particleLimit));
        if (parallel <= 0 || !recipe.isRecipeInputEqual(false, false, parallel, fluids, items)) return false;

        // Roll once per paid task. Output retries and saves must retain these exact rolls.
        ArrayList<ItemStack> products = new ArrayList<>();
        ArrayList<FluidStack> effluents = new ArrayList<>();
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack stack = recipe.getOutput(i);
            if (stack == null) continue;
            long rolls = ParallelHelper.calculateIntegralChancedOutputMultiplier(recipe.getOutputChance(i), parallel);
            ParallelHelper.addItemsLong(products, stack, rolls * stack.stackSize);
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            FluidStack stack = recipe.getFluidOutput(i);
            if (stack == null) continue;
            long rolls = ParallelHelper
                .calculateIntegralChancedOutputMultiplier(recipe.getFluidOutputChance(i), parallel);
            ParallelHelper.addFluidsLong(effluents, stack, rolls * stack.amount);
        }
        recipe.consumeInput(parallel, fluids, items);
        startBeamTask(
            thread,
            meta,
            parallel,
            recipe.mEUt,
            products.toArray(new ItemStack[0]),
            effluents.toArray(new FluidStack[0]));
        return true;
    }

    private long available(int id) {
        return Math.max(0L, getParticleStock(id) - getParticleDemand(id));
    }

    // GT counts inputs by fluid ID but debits by fluid and tag. Do not count stacks the debit would skip.
    private static FluidStack[] matchingFluids(GTRecipe recipe, FluidStack[] offered) {
        Map<Fluid, FluidStack> costs = new IdentityHashMap<>();
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            FluidStack[] options = recipe.mAltFluidInputs != null && i < recipe.mAltFluidInputs.length
                ? recipe.mAltFluidInputs[i]
                : null;
            if (options == null) options = new FluidStack[] { recipe.mFluidInputs[i] };
            for (FluidStack cost : options) {
                if (cost == null || cost.amount <= 0) continue;
                FluidStack previous = costs.put(cost.getFluid(), cost);
                if (previous != null && !previous.isFluidEqual(cost)) return new FluidStack[0];
            }
        }
        return Arrays.stream(offered)
            .filter(stack -> stack.isFluidEqual(costs.get(stack.getFluid())))
            .toArray(FluidStack[]::new);
    }

    /**
     * Read each hatch once per GT input window. Different ME hatches can expose the same stock as distinct
     * extracted stacks. Pick a single live debit target per grid and resource, shared even across paint colors.
     */
    private final class Inputs {

        private final Map<MTEHatchInputBus, List<ItemStack>> busses = new LinkedHashMap<>();
        private final Map<MTEHatchInput, List<FluidStack>> hatches = new LinkedHashMap<>();
        private boolean bussesIndexed;
        private int colors;

        // Avoid walking an entire ME item network when only the accelerator needs its booster.
        void indexBusses() {
            if (bussesIndexed) return;
            bussesIndexed = true;
            Map<IGrid, Map<GTUtility.ItemId, ItemStack>> networkItems = new IdentityHashMap<>();
            for (MTEHatchInputBus bus : filterValidMTEs(mInputBusses)) {
                if (bus instanceof IDualInputHatch) continue;
                bus.mRecipeMap = beamcrafterRecipes;
                List<ItemStack> list = new ArrayList<>();
                Map<GTUtility.ItemId, ItemStack> grid = null;
                if (bus instanceof MTEHatchInputBusME me) {
                    try {
                        grid = networkItems.computeIfAbsent(
                            me.getProxy()
                                .getGrid(),
                            ignored -> new HashMap<>());
                    } catch (GridAccessException ignored) {
                        // The manual and circuit slots are local to the bus.
                    }
                }
                for (int slot = bus.getSizeInventory() - 1; slot >= 0; slot--) {
                    ItemStack stack = bus.getStackInSlot(slot);
                    if (stack == null) continue;
                    if (bus instanceof MTEHatchInputBusME me && stack != me.mInventory[me.getManualSlot()]
                        && stack != me.mInventory[me.getCircuitSlot()]) {
                        if (grid == null || stack.stackSize <= 0) continue;
                        // GT's recipe trie deduplicates ingredients by linear search. Keep the candidate set small
                        // even when an inventory bus exposes every item in the grid, retaining ore substitutions.
                        if (!beamcrafterRecipes.containsInput(stack)
                            && !beamcrafterRecipes.containsInput(GTOreDictUnificator.get_nocopy(false, stack)))
                            continue;
                        list.add(grid.computeIfAbsent(GTUtility.ItemId.createNoCopy(stack), ignored -> stack));
                    } else list.add(stack);
                }
                if (bus.getColor() >= 0) colors |= 1 << bus.getColor();
                busses.put(bus, list);
            }
        }

        // prepareBeam quotes the one optional booster before the worker scheduler sees this snapshot.
        Inputs(FluidStack booster) {
            Map<IGrid, Map<GTUtility.FluidId, FluidStack>> networkFluids = new IdentityHashMap<>();
            for (MTEHatchInput hatch : filterValidMTEs(mInputHatches)) {
                if (hatch instanceof MTEHatchSolidifier || hatch instanceof IDualInputHatch) continue;
                setHatchRecipeMap(hatch);
                List<FluidStack> list = new ArrayList<>();
                if (hatch instanceof MTEHatchInputME me) {
                    try {
                        Map<GTUtility.FluidId, FluidStack> grid = networkFluids.computeIfAbsent(
                            me.getProxy()
                                .getGrid(),
                            ignored -> new HashMap<>());
                        for (FluidStack stack : me.getStoredFluids()) {
                            if (stack == null || stack.amount <= 0) continue;
                            if (!beamcrafterRecipes.containsInput(stack) && !stack.isFluidEqual(booster)) continue;
                            GTUtility.FluidId id = GTUtility.FluidId.createNoCopy(stack.getFluid(), null, stack.tag);
                            list.add(grid.computeIfAbsent(id, ignored -> stack));
                        }
                    } catch (GridAccessException ignored) {
                        continue;
                    }
                } else if (hatch instanceof MTEHatchMultiInput multi) {
                    Collections.addAll(list, multi.getStoredFluid());
                } else if (hatch instanceof MTEHatchInputDebug debug) {
                    for (FluidStack fluid : debug.getFluidList()) {
                        if (fluid != null) list.add(new FluidStack(fluid, Integer.MAX_VALUE));
                    }
                } else list.add(hatch.getFillableStack());
                if (hatch.getColor() >= 0) colors |= 1 << hatch.getColor();
                hatches.put(hatch, list);
            }
        }

        FluidStack[] fluidsFor(int color, boolean all) {
            List<FluidStack> offered = new ArrayList<>();
            hatches.forEach(
                (hatch, list) -> {
                    if (all || hatch.getColor() == -1 || hatch.getColor() == color) offered.addAll(list);
                });
            return liveFluids(offered.toArray(new FluidStack[0]));
        }

        boolean tryGroup(WorkThread thread, int limit, long budget, int color) {
            FluidStack[] fluids = fluidsFor(color, false);
            List<ItemStack> items = new ArrayList<>();
            for (var entry : busses.entrySet()) {
                int dye = entry.getKey()
                    .getColor();
                if (dye != -1 && dye != color) continue;
                if (isInputSeparationEnabled()) {
                    if (tryRecipe(thread, limit, budget, entry.getValue(), fluids)) return true;
                } else items.addAll(entry.getValue());
            }
            return tryRecipe(thread, limit, budget, items, fluids);
        }
    }
}
