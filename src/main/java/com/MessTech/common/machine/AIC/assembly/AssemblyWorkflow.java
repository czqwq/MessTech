package com.MessTech.common.machine.AIC.assembly;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.recipe.MTRecipeMaps;

import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;

/** A persisted ordered program. Every step resolves back to a live native recipe before publication/execution. */
public final class AssemblyWorkflow {

    public static final int MAX_STEPS = 256;
    public String name = "";
    public final List<Step> steps = new ArrayList<>();
    public boolean published;
    public int version = 2;
    public boolean omitReusableInputs = true;
    public boolean netSettlement = true;
    private List<Step> compiledSteps;
    private Compiled compiledCache;
    private boolean compiledOmitReusableInputs;
    private boolean compiledNetSettlement;
    private static final Map<String, Map<NBTTagCompound, GTRecipe>> RECIPE_INDEX = new HashMap<>();
    private static final Map<String, Integer> RECIPE_COUNTS = new HashMap<>();

    public record Step(ItemStack module, String pool, NBTTagCompound recipe, long operations) {

        public GTRecipe resolve() {
            RecipeMap<?> map = RecipeMap.ALL_RECIPE_MAPS.get(pool);
            if (map == null) return null;
            if (RECIPE_COUNTS.getOrDefault(pool, -1) != map.getAllRecipes()
                .size()) {
                Map<NBTTagCompound, GTRecipe> index = new HashMap<>();
                for (GTRecipe candidate : map.getAllRecipes()) {
                    if (!ordinaryRecipe(candidate)) continue;
                    NBTTagCompound signature = signature(candidate);
                    index.putIfAbsent(signature, candidate);
                    // The first metadata-aware editor did not yet persist positional stacks.
                    NBTTagCompound previous = (NBTTagCompound) signature.copy();
                    previous.removeTag("orderedInputs");
                    previous.removeTag("orderedOutputs");
                    previous.removeTag("orderedFluidInputs");
                    previous.removeTag("orderedFluidOutputs");
                    index.putIfAbsent(previous, candidate);
                    // Existing saves predate metadata/input-chance fingerprints.
                    if (candidate.mSpecialValue == 0 && candidate.mSpecialItems == null
                        && candidate.getMetadataStorage()
                            .getEntries()
                            .isEmpty()) {
                        NBTTagCompound legacy = (NBTTagCompound) signature.copy();
                        legacy.removeTag("conditions");
                        legacy.removeTag("inputChances");
                        legacy.removeTag("fluidInputChances");
                        legacy.removeTag("orderedInputs");
                        legacy.removeTag("orderedOutputs");
                        legacy.removeTag("orderedFluidInputs");
                        legacy.removeTag("orderedFluidOutputs");
                        index.putIfAbsent(legacy, candidate);
                    }
                }
                RECIPE_INDEX.put(pool, index);
                RECIPE_COUNTS.put(
                    pool,
                    map.getAllRecipes()
                        .size());
            }
            Map<NBTTagCompound, GTRecipe> index = RECIPE_INDEX.get(pool);
            GTRecipe match = index.get(recipe);
            if (match != null || map != MTRecipeMaps.aicExoticModuleRecipes) return match;
            // Before the exotic pool was sorted, each JVM could enumerate its plasmas in a different order.
            for (var entry : index.entrySet()) {
                if (matchesLegacyExotic(recipe, entry.getKey())) return entry.getValue();
            }
            return null;
        }

        public NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setTag("module", module.writeToNBT(new NBTTagCompound()));
            tag.setString("pool", pool);
            tag.setTag("recipe", recipe.copy());
            tag.setLong("operations", operations);
            return tag;
        }
    }

    static boolean matchesLegacyExotic(NBTTagCompound saved, NBTTagCompound current) {
        // Preserve the complete fingerprint, including NBT, multiplicity and any positional probabilities.
        for (int chance : current.getIntArray("fluidInputChances")) if (chance != 10000) return false;
        NBTTagCompound normalized = (NBTTagCompound) saved.copy();
        for (String key : List.of("in", "orderedFluidInputs")) {
            if (!current.hasKey(key)) continue;
            if (!saved.hasKey(key, 9)) return false;
            NBTTagList oldList = saved.getTagList(key, 10);
            NBTTagList newList = current.getTagList(key, 10);
            if (oldList.tagCount() != newList.tagCount()) return false;
            Map<NBTTagCompound, Integer> counts = new HashMap<>();
            for (int i = 0; i < oldList.tagCount(); i++) {
                counts.merge(oldList.getCompoundTagAt(i), 1, Integer::sum);
                counts.merge(newList.getCompoundTagAt(i), -1, Integer::sum);
            }
            for (int count : counts.values()) if (count != 0) return false;
            normalized.setTag(key, newList);
        }
        return current.equals(normalized);
    }

    private static GTRecipe preserveExoticOrder(Step step, GTRecipe accounting) {
        // A restored AE CPU compares the entire encoded pattern, including the input list order. resolve() has
        // already verified the full multiset. Reorder only the private accounting copy for the saved workflow.
        NBTTagList slots = step.recipe.getTagList("orderedFluidInputs", 10);
        if (slots.tagCount() == 0 || slots.equals(orderedFluids(accounting.mFluidInputs))) return accounting;
        if (slots.tagCount() != accounting.mFluidInputs.length) throw new IllegalArgumentException("recipe");
        GTRecipe ordered = accounting.copy();
        for (int i = 0; i < slots.tagCount(); i++) {
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(slots.getCompoundTagAt(i));
            if (fluid == null) throw new IllegalArgumentException("recipe");
            ordered.mFluidInputs[i] = fluid;
        }
        return ordered;
    }

    public record Compiled(AssemblyResources inputs, AssemblyResources outputs, BigInteger energy, long voltage,
        List<Step> steps, List<Long> operations) {}

    public Compiled compile() {
        if (compiledCache != null && compiledOmitReusableInputs == omitReusableInputs
            && compiledNetSettlement == netSettlement
            && compiledSteps.equals(steps)) return compiledCache;
        if (steps.isEmpty() || steps.size() > MAX_STEPS) throw new IllegalArgumentException("empty");
        AssemblyResources inputs = new AssemblyResources();
        AssemblyResources stock = new AssemblyResources();
        BigInteger energy = BigInteger.ZERO;
        long voltage = 0;
        List<Long> counts = new ArrayList<>();
        AssemblySettlement settlement = netSettlement ? new AssemblySettlement() : null;
        for (Step step : steps) {
            GTRecipe recipe = step.resolve();
            if (recipe == null || step.operations <= 0
                || !AssemblyMachineCatalog.permits(step.module, step.pool, recipe))
                throw new IllegalArgumentException("recipe");
            GTRecipe accounting = AssemblyRecipeConditions.accountingRecipe(step.pool, recipe, omitReusableInputs);
            if (MTRecipeMaps.aicExoticModuleRecipes.unlocalizedName.equals(step.pool))
                accounting = preserveExoticOrder(step, accounting);
            long operations = effectiveOperations(accounting, step.operations, version);
            counts.add(operations);
            if (netSettlement) {
                settlement.add(accounting, operations, version < 2);
            } else {
                AssemblyResources needed = chanceInputs(accounting, operations);
                AssemblyResources produced = chanceOutputs(accounting, operations);
                // Old accepted uplink jobs retain their original borrowed-tool accounting.
                AssemblyResources catalysts = omitReusableInputs ? new AssemblyResources()
                    : AssemblyRecipeConditions.catalysts(recipe, MTItemProcessingModule.isDebug(step.module));
                // A zero-sized native input is a reusable tool/circuit. Borrow one from AE and return it at the end.
                for (ItemStack catalyst : recipe.mInputs) {
                    if (omitReusableInputs || catalyst == null || catalyst.stackSize != 0) continue;
                    IAEStack<?> resource = AEItemStack.create(catalyst.copy())
                        .setStackSize(1);
                    if (catalysts.amount(resource) == 0) catalysts.add(resource, 1);
                }
                for (IAEStack<?> catalyst : catalysts.stacks()) {
                    long missing = Math.max(0, catalyst.getStackSize() - stock.amount(catalyst));
                    inputs.add(catalyst, missing);
                    stock.add(catalyst, missing);
                }
                // Only earlier outputs can feed a later step. A later output cannot erase a required seed input.
                for (IAEStack<?> resource : needed.stacks()) {
                    long amount = resource.getStackSize();
                    // Keep the step's reusable tools available even if the same identity is also consumed.
                    long available = Math.max(0, stock.amount(resource) - catalysts.amount(resource));
                    long reused = Math.min(available, amount);
                    stock.add(resource, -reused);
                    inputs.add(resource, amount - reused);
                }
                stock.addAll(produced, 1);
            }
            energy = energy.add(
                BigInteger.valueOf(recipe.mEUt)
                    .multiply(BigInteger.valueOf(recipe.mDuration))
                    .multiply(BigInteger.valueOf(operations)));
            voltage = Math.max(voltage, recipe.mEUt);
        }
        if (netSettlement) {
            AssemblySettlement.Result result = settlement.finish();
            inputs = result.inputs();
            stock = result.outputs();
        } else if (inputs.isEmpty() || stock.isEmpty()) throw new IllegalArgumentException("empty");
        compiledSteps = List.copyOf(steps);
        compiledOmitReusableInputs = omitReusableInputs;
        compiledNetSettlement = netSettlement;
        compiledCache = new Compiled(inputs, stock, energy, voltage, compiledSteps, List.copyOf(counts));
        return compiledCache;
    }

    public static boolean ordinaryRecipe(GTRecipe recipe) {
        if (!recipe.mEnabled || recipe.mFakeRecipe || recipe.mEUt <= 0 || recipe.mDuration <= 0) return false;
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            if (recipe.getOutputChance(i) < 0 || recipe.getOutputChance(i) > 10000) return false;
        }
        for (int i = 0; i < recipe.mInputs.length; i++)
            if (recipe.getInputChance(i) < 0 || recipe.getInputChance(i) > 10000) return false;
        for (int i = 0; i < recipe.mFluidInputs.length; i++)
            if (recipe.getFluidInputChance(i) < 0 || recipe.getFluidInputChance(i) > 10000) return false;
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            if (recipe.getFluidOutputChance(i) < 0 || recipe.getFluidOutputChance(i) > 10000) return false;
        }
        return true;
    }

    public static long probabilityBatch(GTRecipe recipe) {
        long result = 1;
        int[][] arrays = { recipe.mInputChances, recipe.mOutputChances, recipe.mFluidInputChances,
            recipe.mFluidOutputChances };
        for (int[] chances : arrays) {
            if (chances == null) continue;
            for (int chance : chances) {
                if (chance <= 0 || chance >= 10000) continue;
                long denominator = 10000L / BigInteger.valueOf(10000)
                    .gcd(BigInteger.valueOf(chance))
                    .longValue();
                result = Math.multiplyExact(
                    result / BigInteger.valueOf(result)
                        .gcd(BigInteger.valueOf(denominator))
                        .longValue(),
                    denominator);
            }
        }
        return result;
    }

    public static long effectiveOperations(GTRecipe recipe, long requested, int version) {
        if (version < 2) return requested;
        long batch = probabilityBatch(recipe);
        return Math.multiplyExact(Math.addExact((requested - 1) / batch, 1), batch);
    }

    private static AssemblyResources chanceInputs(GTRecipe recipe, long operations) {
        AssemblyResources result = new AssemblyResources();
        for (int i = 0; i < recipe.mInputs.length; i++) {
            ItemStack item = recipe.mInputs[i];
            if (item != null && item.stackSize > 0) result
                .add(AEItemStack.create(item), chanceAmount(item.stackSize, operations, recipe.getInputChance(i)));
        }
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            var fluid = recipe.mFluidInputs[i];
            if (fluid != null && fluid.amount > 0) result
                .add(AEFluidStack.create(fluid), chanceAmount(fluid.amount, operations, recipe.getFluidInputChance(i)));
        }
        return result;
    }

    private static long chanceAmount(int amount, long operations, int chance) {
        return BigInteger.valueOf(amount)
            .multiply(BigInteger.valueOf(operations))
            .multiply(BigInteger.valueOf(chance))
            .divide(BigInteger.valueOf(10000))
            .longValueExact();
    }

    /** Box-style expected outputs, rounded once per native output after multiplying the whole step. */
    private static AssemblyResources chanceOutputs(GTRecipe recipe, long operations) {
        AssemblyResources result = new AssemblyResources();
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack stack = recipe.mOutputs[i];
            if (stack != null && stack.stackSize > 0) result
                .add(AEItemStack.create(stack), chanceAmount(stack.stackSize, operations, recipe.getOutputChance(i)));
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            var fluid = recipe.mFluidOutputs[i];
            if (fluid != null && fluid.amount > 0) result.add(
                AEFluidStack.create(fluid),
                chanceAmount(fluid.amount, operations, recipe.getFluidOutputChance(i)));
        }
        return result;
    }

    public static AssemblyResources inputs(GTRecipe recipe) {
        AssemblyResources result = new AssemblyResources();
        for (ItemStack stack : recipe.mInputs) {
            if (stack != null && stack.stackSize > 0) result.add(AEItemStack.create(stack), stack.stackSize);
        }
        for (var fluid : recipe.mFluidInputs) {
            if (fluid != null && fluid.amount > 0) result.add(AEFluidStack.create(fluid), fluid.amount);
        }
        return result;
    }

    public static AssemblyResources outputs(GTRecipe recipe) {
        AssemblyResources result = new AssemblyResources();
        for (ItemStack stack : recipe.mOutputs) {
            if (stack != null && stack.stackSize > 0) result.add(AEItemStack.create(stack), stack.stackSize);
        }
        for (var fluid : recipe.mFluidOutputs) {
            if (fluid != null && fluid.amount > 0) result.add(AEFluidStack.create(fluid), fluid.amount);
        }
        return result;
    }

    public static NBTTagCompound signature(GTRecipe recipe) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("in", inputs(recipe).write());
        tag.setTag("out", outputs(recipe).write());
        NBTTagList catalysts = new NBTTagList();
        for (ItemStack stack : recipe.mInputs) {
            if (stack != null && stack.stackSize == 0) {
                ItemStack copy = stack.copy();
                copy.stackSize = 1;
                catalysts.appendTag(copy.writeToNBT(new NBTTagCompound()));
            }
        }
        tag.setTag("catalysts", catalysts);
        tag.setInteger("eu", recipe.mEUt);
        tag.setInteger("ticks", recipe.mDuration);
        tag.setInteger("special", recipe.mSpecialValue);
        int[] itemChances = new int[recipe.mOutputs.length];
        int[] fluidChances = new int[recipe.mFluidOutputs.length];
        for (int i = 0; i < itemChances.length; i++) itemChances[i] = recipe.getOutputChance(i);
        for (int i = 0; i < fluidChances.length; i++) fluidChances[i] = recipe.getFluidOutputChance(i);
        tag.setIntArray("itemChances", itemChances);
        tag.setIntArray("fluidChances", fluidChances);
        int[] inputChances = new int[recipe.mInputs.length];
        int[] fluidInputChances = new int[recipe.mFluidInputs.length];
        for (int i = 0; i < inputChances.length; i++) inputChances[i] = recipe.getInputChance(i);
        for (int i = 0; i < fluidInputChances.length; i++) fluidInputChances[i] = recipe.getFluidInputChance(i);
        tag.setIntArray("inputChances", inputChances);
        tag.setIntArray("fluidInputChances", fluidInputChances);
        tag.setTag("conditions", AssemblyRecipeConditions.signature(recipe));
        // Chance arrays are positional: aggregating identities alone can alias two different recipes.
        tag.setTag("orderedInputs", orderedItems(recipe.mInputs));
        tag.setTag("orderedOutputs", orderedItems(recipe.mOutputs));
        tag.setTag("orderedFluidInputs", orderedFluids(recipe.mFluidInputs));
        tag.setTag("orderedFluidOutputs", orderedFluids(recipe.mFluidOutputs));
        return tag;
    }

    private static NBTTagList orderedItems(ItemStack[] stacks) {
        NBTTagList list = new NBTTagList();
        for (ItemStack stack : stacks) {
            NBTTagCompound entry = new NBTTagCompound();
            if (stack != null) {
                stack.writeToNBT(entry);
                entry.setInteger("amount", stack.stackSize);
            }
            list.appendTag(entry);
        }
        return list;
    }

    private static NBTTagList orderedFluids(FluidStack[] stacks) {
        NBTTagList list = new NBTTagList();
        for (var stack : stacks) {
            NBTTagCompound entry = new NBTTagCompound();
            if (stack != null) stack.writeToNBT(entry);
            list.appendTag(entry);
        }
        return list;
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("name", name);
        tag.setBoolean("published", published);
        tag.setInteger("version", version);
        tag.setBoolean("omitReusableInputs", omitReusableInputs);
        tag.setBoolean("netSettlement", netSettlement);
        NBTTagList list = new NBTTagList();
        for (Step step : steps) list.appendTag(step.write());
        tag.setTag("steps", list);
        return tag;
    }

    public static AssemblyWorkflow read(NBTTagCompound tag) {
        AssemblyWorkflow workflow = new AssemblyWorkflow();
        workflow.name = tag.getString("name");
        workflow.published = tag.getBoolean("published");
        workflow.version = tag.hasKey("version") ? tag.getInteger("version") : 1;
        // An absent flag is a legacy snapshot, including already paid/queued AE work.
        workflow.omitReusableInputs = tag.getBoolean("omitReusableInputs");
        workflow.netSettlement = tag.getBoolean("netSettlement");
        NBTTagList list = tag.getTagList("steps", 10);
        if (list.tagCount() > MAX_STEPS) return workflow;
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            ItemStack module = ItemStack.loadItemStackFromNBT(entry.getCompoundTag("module"));
            if (module == null || entry.getLong("operations") <= 0) {
                workflow.published = false;
                workflow.steps.clear();
                return workflow;
            }
            workflow.steps.add(
                new Step(module, entry.getString("pool"), entry.getCompoundTag("recipe"), entry.getLong("operations")));
        }
        return workflow;
    }
}
