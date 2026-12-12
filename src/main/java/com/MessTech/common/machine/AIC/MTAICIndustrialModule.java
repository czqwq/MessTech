package com.MessTech.common.machine.AIC;

import static gregtech.api.util.GTRecipeConstants.*;
import static gregtech.common.misc.WirelessNetworkManager.addEUToGlobalEnergyMap;
import static gregtech.common.misc.WirelessNetworkManager.getUserEU;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMETransaction;
import com.MessTech.common.machine.AIC.assembly.AssemblyRecipeConditions;
import com.MessTech.common.machine.AIC.assembly.AssemblyResources;
import com.MessTech.common.machine.AIC.assembly.AssemblyWorkflow;
import com.MessTech.init.MessTech;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.RecipeMetadataKey;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTWaila;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.ParallelHelper;
import gregtech.api.util.VoidProtectionHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderStack;

/** Prepaid native recipes with persistent long outputs and transactional stocking-ME input extraction. */
public abstract class MTAICIndustrialModule extends MTEAICModuleBase {

    private static final Set<RecipeMetadataKey<?>> PASSIVE_METADATA = Set.of(
        CLEANROOM,
        LOW_GRAVITY,
        RECYCLE,
        MATERIAL,
        OREDICT_INPUT,
        ADDITIVE_AMOUNT,
        SKIP_CELL_RECIPE_GENERATION,
        NO_GAS,
        NO_GAS_CIRCUIT_CONFIG);

    private AssemblyResources running = new AssemblyResources();
    private AssemblyResources pending = new AssemblyResources();
    private int remainingTicks;
    private int totalTicks;
    private int runningParallel;
    private int runningMode;
    private int searchCooldown;
    private String status = "aic.industrial.status.idle";
    private GTRecipe cachedRecipe;
    private RecipeMap<?> cachedMap;
    private GTRecipe signedRecipe;
    private RecipeMap<?> signedMap;
    private NBTTagCompound cachedIdentity;

    protected MTAICIndustrialModule(int id, String name, String regional) {
        super(id, name, regional);
    }

    protected MTAICIndustrialModule(String name) {
        super(name);
    }

    public abstract RecipeMap<?>[] recipeModes();

    protected abstract String moduleKey();

    protected abstract int speed(GTRecipe recipe);

    protected abstract int energyNumerator(GTRecipe recipe, int parallel);

    protected abstract int energyDenominator(GTRecipe recipe, int parallel);

    @Override
    public final RecipeMap<?> getRecipeMap() {
        RecipeMap<?>[] maps = recipeModes();
        return maps[Math.max(0, Math.min(machineMode, maps.length - 1))];
    }

    @Override
    public java.util.Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(recipeModes());
    }

    @Override
    public int totalMachineMode() {
        return recipeModes().length;
    }

    @Override
    public String getMachineModeName(int mode) {
        RecipeMap<?>[] maps = recipeModes();
        return StatCollector.translateToLocal(maps[Math.max(0, Math.min(mode, maps.length - 1))].unlocalizedName);
    }

    @Override
    public void setMachineMode(int mode) {
        if (remainingTicks > 0) return;
        int next = Math.max(0, Math.min(mode, recipeModes().length - 1));
        if (next == machineMode) return;
        super.setMachineMode(next);
        cachedRecipe = null;
        searchCooldown = 0;
        onModeChanged();
        markDirty();
    }

    protected void onModeChanged() {}

    @Override
    protected boolean supportsCraftingMEBuffer() {
        return true;
    }

    @Override
    public CheckRecipeResult checkProcessing() {
        // The persistent prepaid task below owns timing and delivery.
        return CheckRecipeResultRegistry.NO_RECIPE;
    }

    @Override
    public boolean showRecipeTextInGUI() {
        return false;
    }

    @Override
    public boolean shouldDisplayCheckRecipeResult() {
        return true;
    }

    @Override
    protected void runMachine(IGregTechTileEntity base, long tick) {
        // This engine owns processing; do not open a second native ME input session.
    }

    @Override
    protected MTEMultiBlockBaseGui<?> getGui() {
        return new MTAICIndustrialGui(this);
    }

    public boolean hasIndustrialTask() {
        return remainingTicks > 0;
    }

    protected boolean ready() {
        return mStartUpCheck < 0 && mMachine && isConnected() && getBaseMetaTileEntity().isAllowedToWork();
    }

    public int remainingTicks() {
        return remainingTicks;
    }

    public int totalTicks() {
        return totalTicks;
    }

    public int runningParallel() {
        return runningParallel;
    }

    public String paidEnergy() {
        return costingEU.bitLength() < 24 ? String.format("%,d", costingEU)
            : new BigDecimal(costingEU).round(new MathContext(4))
                .stripTrailingZeros()
                .toEngineeringString();
    }

    public int pendingTypes() {
        return pending.stacks()
            .size();
    }

    public int mechanismValue() {
        return 0;
    }

    public String mechanismKey() {
        return "";
    }

    protected void onIdleTick() {}

    protected void onWorkingTick() {}

    protected void onBatchStarted(GTRecipe recipe, NBTTagCompound identity) {}

    protected void onBatchFinished(int elapsed, int mode) {}

    protected void writeMechanism(NBTTagCompound tag) {}

    protected void readMechanism(NBTTagCompound tag) {}

    protected void commitOutputs(GTRecipe recipe, NBTTagCompound identity, OutputPlan plan) {}

    protected boolean usesAverageOutputs(GTRecipe recipe, NBTTagCompound identity) {
        return false;
    }

    protected int[] outputRemainders(NBTTagCompound identity, int slots) {
        return new int[slots];
    }

    protected static boolean hasProbabilisticInputs(GTRecipe recipe) {
        for (int i = 0; i < recipe.mInputs.length; i++) {
            int chance = recipe.getInputChance(i);
            if (chance > 0 && chance < 10000) return true;
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            int chance = recipe.getFluidInputChance(i);
            if (chance > 0 && chance < 10000) return true;
        }
        return false;
    }

    protected static boolean hasProbabilisticOutputs(GTRecipe recipe) {
        for (int i = 0; i < recipe.mOutputs.length; i++)
            if (recipe.getOutputChance(i) > 0 && recipe.getOutputChance(i) < 10000) return true;
        for (int i = 0; i < recipe.mFluidOutputs.length; i++)
            if (recipe.getFluidOutputChance(i) > 0 && recipe.getFluidOutputChance(i) < 10000) return true;
        return false;
    }

    /** Subclasses may explicitly replace a native machine requirement. */
    protected boolean permitsMetadata(RecipeMetadataKey<?> key) {
        return PASSIVE_METADATA.contains(key);
    }

    /** The original map owns matching; unknown native requirements are rejected. */
    private boolean permits(GTRecipe recipe) {
        if (!AssemblyWorkflow.ordinaryRecipe(recipe) || recipe.mNeedsEmptyOutput) return false;
        if (recipe.mEUt > getProcessingVoltage()) {
            status = "aic.industrial.status.voltage";
            return false;
        }
        if (recipe.mSpecialValue != 0 && recipe.mSpecialValue != -100
            && recipe.mSpecialValue != -200
            && recipe.mSpecialValue != -300) return false;
        if (recipe.mSpecialItems != null && !(recipe.mSpecialItems instanceof ItemStack)) return false;
        if (recipe.mSpecialItems instanceof ItemStack special && !GTUtility.areStacksEqual(special, mInventory[1]))
            return false;
        for (var entry : recipe.getMetadataStorage()
            .getEntries()) {
            if (!permitsMetadata(entry.getKey())) return false;
        }
        if (!AssemblyRecipeConditions.environmentPermits(this, recipe)) {
            status = "aic.industrial.status.environment";
            return false;
        }
        return getRecipeMap() != RecipeMaps.formingPressRecipes || recipe.mCanBeBuffered;
    }

    protected final NBTTagCompound recipeIdentity(GTRecipe recipe) {
        RecipeMap<?> map = getRecipeMap();
        if (signedRecipe == recipe && signedMap == map) return cachedIdentity;
        NBTTagCompound identity = AssemblyWorkflow.signature(recipe);
        identity.setString("pool", map.unlocalizedName);
        identity.setString(
            "class",
            recipe.getClass()
                .getName());
        identity.setBoolean("nbt", recipe.isNBTSensitive);
        if (recipe instanceof GTRecipe.GTRecipe_WithAlt alternate) {
            NBTTagList itemAlternatives = new NBTTagList();
            if (alternate.mOreDictAlt != null) for (ItemStack[] slot : alternate.mOreDictAlt) {
                NBTTagCompound row = new NBTTagCompound();
                NBTTagList items = new NBTTagList();
                if (slot != null) for (ItemStack item : slot) {
                    if (item == null) continue;
                    NBTTagCompound entry = item.writeToNBT(new NBTTagCompound());
                    entry.setInteger("amount", item.stackSize);
                    items.appendTag(entry);
                }
                row.setTag("items", items);
                itemAlternatives.appendTag(row);
            }
            identity.setTag("itemAlternatives", itemAlternatives);
            if (alternate.mOreDictIds != null) identity.setIntArray("oreDictIds", alternate.mOreDictIds.clone());
        }
        NBTTagList alternatives = new NBTTagList();
        if (recipe.mAltFluidInputs != null) {
            for (FluidStack[] slot : recipe.mAltFluidInputs) {
                NBTTagCompound row = new NBTTagCompound();
                NBTTagList fluids = new NBTTagList();
                if (slot != null) for (FluidStack fluid : slot) {
                    if (fluid != null) fluids.appendTag(fluid.writeToNBT(new NBTTagCompound()));
                }
                row.setTag("fluids", fluids);
                alternatives.appendTag(row);
            }
        }
        identity.setTag("alternatives", alternatives);
        signedRecipe = recipe;
        signedMap = map;
        cachedIdentity = identity;
        return identity;
    }

    private BigInteger energy(GTRecipe recipe, int parallel) {
        BigInteger numerator = BigInteger.valueOf(recipe.mEUt)
            .multiply(BigInteger.valueOf(recipe.mDuration))
            .multiply(BigInteger.valueOf(parallel))
            .multiply(BigInteger.valueOf(energyNumerator(recipe, parallel)));
        BigInteger denominator = BigInteger.valueOf(energyDenominator(recipe, parallel));
        return numerator.add(denominator.subtract(BigInteger.ONE))
            .divide(denominator);
    }

    /** Constant coefficients per band allow searching across bulk-discount boundaries. */
    protected int[] parallelBandStarts() {
        return new int[] { 1 };
    }

    private int affordableParallel(GTRecipe recipe, int limit) {
        if (ownerUUID == null) return 0;
        BigInteger balance = getUserEU(ownerUUID);
        int[] bands = parallelBandStarts();
        int best = 0;
        for (int i = 0; i < bands.length; i++) {
            int start = bands[i];
            int end = Math.min(limit, i + 1 < bands.length ? bands[i + 1] - 1 : Integer.MAX_VALUE);
            if (start > end) continue;
            BigInteger unit = BigInteger.valueOf(recipe.mEUt)
                .multiply(BigInteger.valueOf(recipe.mDuration))
                .multiply(BigInteger.valueOf(energyNumerator(recipe, start)));
            int count = balance.multiply(BigInteger.valueOf(energyDenominator(recipe, start)))
                .divide(unit)
                .min(BigInteger.valueOf(end))
                .intValue();
            if (count >= start) best = Math.max(best, count);
        }
        return best;
    }

    protected static final class OutputPlan {

        final AssemblyResources resources = new AssemblyResources();
        final int[] remainders;
        final boolean averaged;

        OutputPlan(int[] remainders, boolean averaged) {
            this.remainders = remainders;
            this.averaged = averaged;
        }
    }

    private OutputPlan outputs(GTRecipe recipe, NBTTagCompound identity, int parallel) {
        boolean averaged = usesAverageOutputs(recipe, identity);
        int[] remainders = averaged ? outputRemainders(identity, recipe.mOutputs.length + recipe.mFluidOutputs.length)
            : new int[0];
        OutputPlan plan = new OutputPlan(remainders, averaged);
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack stack = recipe.mOutputs[i];
            if (stack == null || stack.stackSize <= 0) continue;
            plan.resources.add(
                AEItemStack.create(stack),
                outputAmount(stack.stackSize, recipe.getOutputChance(i), parallel, i, plan));
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            FluidStack fluid = recipe.mFluidOutputs[i];
            if (fluid == null || fluid.amount <= 0) continue;
            plan.resources.add(
                AEFluidStack.create(fluid),
                outputAmount(fluid.amount, recipe.getFluidOutputChance(i), parallel, recipe.mOutputs.length + i, plan));
        }
        return plan;
    }

    private static long outputAmount(int amount, int chance, int parallel, int slot, OutputPlan plan) {
        if (!plan.averaged) return Math
            .multiplyExact((long) amount, ParallelHelper.calculateIntegralChancedOutputMultiplier(chance, parallel));
        BigInteger numerator = BigInteger.valueOf(amount)
            .multiply(BigInteger.valueOf(parallel))
            .multiply(BigInteger.valueOf(chance))
            .add(BigInteger.valueOf(plan.remainders[slot]));
        BigInteger[] result = numerator.divideAndRemainder(BigInteger.valueOf(10000));
        plan.remainders[slot] = result[1].intValueExact();
        return result[0].longValueExact();
    }

    private static final class InputGroup {

        final ItemStack[] items;
        final FluidStack[] fluids;
        final int[] itemAmounts;
        final int[] fluidAmounts;

        InputGroup(Iterable<ItemStack> items, Iterable<FluidStack> fluids) {
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            List<ItemStack> uniqueItems = new ArrayList<>();
            List<FluidStack> uniqueFluids = new ArrayList<>();
            for (ItemStack item : items)
                if (item != null && item.stackSize > 0 && seen.add(item)) uniqueItems.add(item);
            for (FluidStack fluid : fluids)
                if (fluid != null && fluid.amount > 0 && seen.add(fluid)) uniqueFluids.add(fluid);
            this.items = uniqueItems.toArray(new ItemStack[0]);
            this.fluids = uniqueFluids.toArray(new FluidStack[0]);
            itemAmounts = uniqueItems.stream()
                .mapToInt(item -> item.stackSize)
                .toArray();
            fluidAmounts = uniqueFluids.stream()
                .mapToInt(fluid -> fluid.amount)
                .toArray();
        }

        void restore() {
            for (int i = 0; i < items.length; i++) items[i].stackSize = itemAmounts[i];
            for (int i = 0; i < fluids.length; i++) fluids[i].amount = fluidAmounts[i];
        }

        boolean hasDynamicMold() {
            for (ItemStack item : items) {
                if (ItemList.Shape_Mold_Name.isStackEqual(item, false, true)
                    || ItemList.Shape_Mold_Credit.isStackEqual(item, false, true)) return true;
            }
            return false;
        }
    }

    private List<InputGroup> inputGroups() {
        List<InputGroup> groups = new ArrayList<>();
        for (IDualInputHatch hatch : mDualInputHatches) {
            var inventories = hatch.inventories();
            while (inventories.hasNext()) {
                var inventory = inventories.next();
                if (inventory.isEmpty()) continue;
                ItemStack[] items = inventory.getItemInputs();
                FluidStack[] fluids = inventory.getFluidInputs();
                groups.add(
                    new InputGroup(
                        items == null ? List.of() : Arrays.asList(items),
                        fluids == null ? List.of() : Arrays.asList(fluids)));
            }
        }
        groups.add(new InputGroup(getStoredInputs(), getStoredFluids()));
        return groups;
    }

    private boolean tryRecipe(GTRecipe recipe, InputGroup group, AssemblyMETransaction transaction) {
        status = "aic.industrial.status.condition";
        if (!permits(recipe)) return false;
        int limit = (int) Math
            .min(Integer.MAX_VALUE, recipe.maxParallelCalculatedByInputs(Integer.MAX_VALUE, group.fluids, group.items));
        limit = (int) Math.min(
            limit,
            AssemblyWorkflow.outputs(recipe)
                .maximumMultiplier());
        if (limit <= 0) return false;
        VoidProtectionHelper protection = new VoidProtectionHelper().setMachine(this, true, true)
            .setItemOutputs(recipe.mOutputs)
            .setFluidOutputs(recipe.mFluidOutputs)
            .setOutputChanceGetter(recipe::getOutputChance)
            .setFluidOutputChanceGetter(recipe::getFluidOutputChance)
            .setMaxParallel(limit)
            .build();
        limit = protection.getMaxParallel();
        if (limit <= 0) {
            status = "aic.industrial.status.outputs";
            return false;
        }
        int parallel = affordableParallel(recipe, limit);
        if (parallel <= 0) {
            status = "aic.industrial.status.power";
            return false;
        }
        NBTTagCompound identity = recipeIdentity(recipe);
        OutputPlan plan = outputs(recipe, identity, parallel);
        int ticks = (int) Math.max(1L, ((long) recipe.mDuration + speed(recipe) - 1) / speed(recipe));
        BigInteger paid = energy(recipe, parallel);
        if (!addEUToGlobalEnergyMap(ownerUUID, paid.negate())) {
            status = "aic.industrial.status.power";
            return false;
        }
        boolean committed = false;
        try {
            recipe.consumeInput(parallel, group.fluids, group.items);
            finishInputSession();
            if (!checkRecipeResult.wasSuccessful()) {
                status = "aic.industrial.status.transaction";
                return false;
            }
            commitOutputs(recipe, identity, plan);
            onBatchStarted(recipe, identity);
            running = plan.resources;
            remainingTicks = totalTicks = ticks;
            runningParallel = parallel;
            runningMode = machineMode;
            costingEU = paid;
            costingEUText = paid.toString();
            cachedRecipe = recipe.mCanBeBuffered ? recipe : null;
            cachedMap = getRecipeMap();
            status = "aic.industrial.status.running";
            committed = true;
            markDirty();
            return true;
        } finally {
            if (!committed) {
                try {
                    // Close deferred ME extraction before restoring snapshots or refunding withdrawals.
                    if (isRecipeProcessing) finishInputSession();
                } finally {
                    group.restore();
                    pending.addAll(transaction.rollback(), 1);
                    addEUToGlobalEnergyMap(ownerUUID, paid);
                    markDirty();
                }
            }
        }
    }

    private void finishInputSession() {
        try {
            // Close every hatch even if one fails; later hatches must not retain a deferred extraction.
            RuntimeException failure = null;
            List<IRecipeProcessingAwareHatch> hatches = new ArrayList<>();
            for (var hatch : mInputBusses)
                if (hatch != null && hatch.isValid() && hatch instanceof IRecipeProcessingAwareHatch aware)
                    hatches.add(aware);
            for (var hatch : mInputHatches)
                if (hatch != null && hatch.isValid() && hatch instanceof IRecipeProcessingAwareHatch aware)
                    hatches.add(aware);
            for (var hatch : hatches) {
                try {
                    setResultIfFailure(hatch.endRecipeProcessing(this));
                } catch (RuntimeException unavailable) {
                    if (failure == null) failure = unavailable;
                    else failure.addSuppressed(unavailable);
                }
            }
            if (failure != null) throw failure;
        } finally {
            // Never retry deferred extraction from the outer finally if an ME hatch throws.
            isRecipeProcessing = false;
        }
    }

    private void startBatch() {
        status = "aic.industrial.status.inputs";
        try (AssemblyMETransaction transaction = new AssemblyMETransaction()) {
            checkRecipeResult = CheckRecipeResultRegistry.SUCCESSFUL;
            try {
                startRecipeProcessing();
                for (InputGroup group : inputGroups()) {
                    if (getRecipeMap() == RecipeMaps.formingPressRecipes && group.hasDynamicMold()) {
                        status = "aic.industrial.status.condition";
                        continue;
                    }
                    var matches = getRecipeMap().findRecipeQuery()
                        .items(group.items)
                        .fluids(group.fluids)
                        .specialSlot(mInventory[1])
                        .cachedRecipe(cachedMap == getRecipeMap() ? cachedRecipe : null)
                        .findAll()
                        .iterator();
                    while (matches.hasNext()) {
                        if (tryRecipe(matches.next(), group, transaction)) return;
                        if (!isRecipeProcessing || !pending.isEmpty()) return;
                    }
                }
            } finally {
                if (isRecipeProcessing) finishInputSession();
                updateSlots();
            }
        } catch (ArithmeticException invalid) {
            status = "aic.industrial.status.overflow";
        } catch (RuntimeException unavailable) {
            status = "aic.industrial.status.transaction";
            MessTech.LOG.warn("AIC industrial recipe transaction failed at {}", getBaseMetaTileEntity(), unavailable);
        }
    }

    private void flushOutputs() {
        for (IAEStack<?> stack : pending.stacks()) {
            long left = stack.getStackSize();
            for (int attempt = 0; attempt < 4 && left > 0; attempt++) {
                int amount = (int) Math.min(left, Integer.MAX_VALUE);
                int accepted;
                if (stack instanceof IAEItemStack item) {
                    ItemStack chunk = item.getItemStack()
                        .copy();
                    chunk.stackSize = amount;
                    ItemEjectionHelper eject = new ItemEjectionHelper(getOutputBusses(), true);
                    accepted = eject.ejectStack(chunk);
                    eject.commit();
                } else {
                    FluidStack chunk = ((IAEFluidStack) stack).getFluidStack()
                        .copy();
                    chunk.amount = amount;
                    addOutputPartial(chunk, getOutputHatches(), true);
                    accepted = amount - chunk.amount;
                }
                if (accepted <= 0) break;
                pending.add(stack, -accepted);
                left -= accepted;
                markDirty();
            }
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        super.onPostTick(base, tick);
        if (!base.isServerSide()) return;
        if (!ready()) {
            onIdleTick();
            syncNativeProgress();
            base.setActive(false);
            return;
        }
        if (remainingTicks > 0) status = "aic.industrial.status.running";
        flushOutputs();
        boolean worked = remainingTicks > 0;
        if (worked) {
            onWorkingTick();
            remainingTicks--;
            if (remainingTicks == 0) {
                pending.addAll(running, 1);
                running = new AssemblyResources();
                onBatchFinished(totalTicks, runningMode);
                recipesDone = recipesDone > Long.MAX_VALUE - runningParallel ? Long.MAX_VALUE
                    : recipesDone + runningParallel;
                flushOutputs();
            }
            markDirty();
        }
        if (remainingTicks == 0 && pending.isEmpty()) {
            if (searchCooldown > 0) searchCooldown--;
            else {
                startBatch();
                searchCooldown = remainingTicks > 0 ? 0 : 19;
            }
        } else if (remainingTicks == 0) status = "aic.industrial.status.outputs";
        if (!worked && remainingTicks == 0) onIdleTick();
        if (worked || remainingTicks > 0) mLastWorkingTick = mTotalRunTime;
        updateRecipeResult();
        syncNativeProgress();
        base.setActive(ready() && remainingTicks > 0);
    }

    private void syncNativeProgress() {
        boolean active = ready() && remainingTicks > 0;
        mMaxProgresstime = active ? totalTicks : 0;
        mProgresstime = active ? totalTicks - remainingTicks : 0;
        mEfficiency = active ? 10000 : 0;
    }

    private void updateRecipeResult() {
        if (!getBaseMetaTileEntity().isAllowedToWork()) return;
        if (remainingTicks > 0) {
            checkRecipeResult = CheckRecipeResultRegistry.NONE;
        } else if (status.equals("aic.industrial.status.inputs")) {
            checkRecipeResult = CheckRecipeResultRegistry.NO_RECIPE;
        } else {
            checkRecipeResult = SimpleCheckRecipeResult
                .ofFailure(status.replace("aic.industrial.status.", "aic.industrial."));
        }
    }

    @Override
    public void onEnableWorking() {
        super.onEnableWorking();
        searchCooldown = 0;
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setInteger("maxProgress", remainingTicks > 0 ? totalTicks : 0);
        tag.setInteger("progress", remainingTicks > 0 ? totalTicks - remainingTicks : 0);
        tag.setFloat("efficiency", 100.0F);
        tag.setBoolean("isActive", ready() && remainingTicks > 0);
        tag.setInteger("outputItemLength", 0);
        tag.setInteger("outputFluidLength", 0);
        AssemblyResources displayed = remainingTicks > 0 ? running : pending;
        List<IAEStack<?>> outputs = displayed.stacks();
        NBTTagList preview = new NBTTagList();
        for (int i = 0; i < Math.min(3, outputs.size()); i++) {
            IAEStack<?> output = outputs.get(i);
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("amount", output.getStackSize());
            if (output instanceof IAEItemStack item) {
                ItemStack display = item.getItemStack()
                    .copy();
                display.stackSize = 1;
                row.setTag("item", display.writeToNBT(new NBTTagCompound()));
                row.setString("icon", TTRenderStack.create(display, true));
            } else {
                FluidStack display = ((IAEFluidStack) output).getFluidStack()
                    .copy();
                display.amount = 1;
                row.setTag("fluid", display.writeToNBT(new NBTTagCompound()));
                row.setString("icon", TTRenderStack.create(GTUtility.getFluidDisplayStack(display, false), true));
            }
            preview.appendTag(row);
        }
        tag.setTag("aicOutputs", preview);
        tag.setInteger("aicOutputCount", outputs.size());
    }

    @Override
    public void getExtraWailaBody(ItemStack itemStack, List<String> tip, NBTTagCompound tag,
        IWailaDataAccessor accessor, IWailaConfigHandler config) {
        super.getExtraWailaBody(itemStack, tip, tag, accessor, config);
        if (tag.getBoolean("incompleteStructure")) return;
        NBTTagList outputs = tag.getTagList("aicOutputs", 10);
        if (outputs.tagCount() > 0) {
            tip.add(StatCollector.translateToLocal("GT5U.waila.producing"));
            for (int i = 0; i < outputs.tagCount(); i++) {
                NBTTagCompound row = outputs.getCompoundTagAt(i);
                String name;
                if (row.hasKey("item")) {
                    ItemStack item = ItemStack.loadItemStackFromNBT(row.getCompoundTag("item"));
                    name = item == null ? "" : item.getDisplayName();
                } else {
                    FluidStack fluid = FluidStack.loadFluidStackFromNBT(row.getCompoundTag("fluid"));
                    name = fluid == null ? "" : fluid.getLocalizedName();
                }
                tip.add(
                    "  " + row.getString("icon")
                        + EnumChatFormatting.AQUA
                        + name
                        + EnumChatFormatting.RESET
                        + " x "
                        + EnumChatFormatting.GOLD
                        + String.format("%,d", row.getLong("amount"))
                        + (row.hasKey("fluid") ? " L" : ""));
            }
            int more = tag.getInteger("aicOutputCount") - outputs.tagCount();
            if (more > 0) tip.add(StatCollector.translateToLocalFormatted("GT5U.waila.producing.andmore", more));
        }
        tip.add(
            GTWaila.getMachineProgressString(
                tag.getBoolean("isActive"),
                tag.getBoolean("isAllowedToWork"),
                tag.getInteger("maxProgress"),
                tag.getInteger("progress")));
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return new MultiblockTooltipBuilder().addMachineType(StatCollector.translateToLocal(moduleKey() + ".name"))
            .addInfo(StatCollector.translateToLocal(moduleKey() + ".pools"))
            .addInfo(StatCollector.translateToLocal(moduleKey() + ".stats"))
            .addInfo(StatCollector.translateToLocal(moduleKey() + ".mechanism"))
            .addInfo(StatCollector.translateToLocal("aic.industrial.tooltip.energy"))
            .addInfo(StatCollector.translateToLocal("aic.industrial.tooltip.parallel"))
            .addInfo(StatCollector.translateToLocal("aic.industrial.tooltip.conditions"))
            .addInfo(StatCollector.translateToLocal("machine.aic.module.requirements"))
            .addStructureInfo(StatCollector.translateToLocal("machine.aic.module.structure"))
            .toolTipFinisher();
    }

    private void writeIndustrialState(NBTTagCompound tag) {
        NBTTagCompound state = new NBTTagCompound();
        state.setInteger("mode", machineMode);
        state.setLong("voltage", getProcessingVoltage());
        state.setTag("running", running.write());
        state.setTag("pending", pending.write());
        state.setInteger("remaining", remainingTicks);
        state.setInteger("total", totalTicks);
        state.setInteger("parallel", runningParallel);
        state.setInteger("runningMode", runningMode);
        state.setString("paid", costingEUText);
        writeMechanism(state);
        tag.setTag("aicIndustrial", state);
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        writeIndustrialState(tag);
    }

    @Override
    public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        writeIndustrialState(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        NBTTagCompound state = tag.getCompoundTag("aicIndustrial");
        machineMode = Math.max(0, Math.min(state.getInteger("mode"), totalMachineMode() - 1));
        if (state.hasKey("voltage")) setProcessingVoltage(state.getLong("voltage"));
        running = AssemblyResources.read(state.getTagList("running", 10));
        pending = AssemblyResources.read(state.getTagList("pending", 10));
        remainingTicks = Math.max(0, state.getInteger("remaining"));
        totalTicks = Math.max(remainingTicks, state.getInteger("total"));
        runningParallel = Math.max(0, state.getInteger("parallel"));
        runningMode = Math.max(0, Math.min(state.getInteger("runningMode"), totalMachineMode() - 1));
        costingEUText = state.hasKey("paid") ? state.getString("paid") : "0";
        costingEU = new BigInteger(costingEUText);
        cachedRecipe = null;
        signedRecipe = null;
        readMechanism(state);
        isConnected = false;
        status = "aic.industrial.status.inputs";
        checkRecipeResult = CheckRecipeResultRegistry.NONE;
        mMaxProgresstime = mProgresstime = 0;
        mOutputItems = null;
        mOutputFluids = null;
    }
}
