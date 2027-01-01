package com.MessTech.common.machine.Base;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.objects.ItemData;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.GTUtility.ItemId;
import gregtech.api.util.ParallelHelper;

/** Match, reserve and debit the same input stacks, including alternatives and locked recipes. */
public final class MTRecipeInputs {

    private static final int ALWAYS = 10000;
    private static final Map<SingleRecipeCheck, Lock> LOCKS = Collections.synchronizedMap(new WeakHashMap<>());

    private MTRecipeInputs() {}

    public static int maxParallel(GTRecipe recipe, int limit, FluidStack[] fluids, ItemStack... items) {
        return maxParallel(recipe, null, limit, fluids, items);
    }

    public static int maxParallel(GTRecipe recipe, SingleRecipeCheck lock, int limit, FluidStack[] fluids,
        ItemStack... items) {
        if (limit <= 0 || (lock != null && lock.getRecipe() != recipe)) return 0;
        return match(recipe, lock, fluids, items).maxParallel(limit);
    }

    public static Plan plan(GTRecipe recipe, int parallel, FluidStack[] fluids, ItemStack... items) {
        return plan(recipe, null, parallel, fluids, items);
    }

    public static Plan plan(GTRecipe recipe, SingleRecipeCheck lock, int parallel, FluidStack[] fluids,
        ItemStack... items) {
        if (parallel <= 0 || (lock != null && lock.getRecipe() != recipe)) return null;
        return match(recipe, lock, fluids, items).plan(parallel, true);
    }

    /** GT persists int costs. Use one full, unrolled run and omit all unrelated inventory from the snapshot. */
    public static SingleRecipeCheck createLock(RecipeMap<?> map, GTRecipe recipe, FluidStack[] fluids,
        ItemStack... items) {
        Plan unit = match(recipe, null, fluids, items).plan(1, false);
        if (unit == null) return null;
        List<ItemStack> before = new ArrayList<>();
        List<ItemStack> catalysts = new ArrayList<>();
        List<FluidStack> beforeFluids = new ArrayList<>();
        Map<Object, Long> totals = new HashMap<>();
        for (int i = 0; i < unit.debits.length; i++) {
            if (unit.snapshots[i] instanceof ItemStack item) {
                item.stackSize = unit.debits[i];
                if (totals.merge(ItemId.createNoCopy(item), (long) item.stackSize, Long::sum) > Integer.MAX_VALUE)
                    return null;
                before.add(item);
                if (item.stackSize == 0) catalysts.add(item);
            } else if (unit.snapshots[i] instanceof FluidStack fluid) {
                fluid.amount = unit.debits[i];
                if (totals.merge(fluid.getFluid(), (long) fluid.amount, Long::sum) > Integer.MAX_VALUE) return null;
                beforeFluids.add(fluid);
            }
        }
        return SingleRecipeCheck.builder(map)
            .setRecipe(recipe)
            .setBefore(before.toArray(new ItemStack[0]), beforeFluids.toArray(new FluidStack[0]))
            .setAfter(catalysts.toArray(new ItemStack[0]), new FluidStack[0])
            .build();
    }

    // SingleRecipeCheck exposes its ingredient choices only via NBT. Cache these immutable costs for the lock's
    // lifetime. GT stores only the fluid name, so recipe matching must independently enforce the fluid tag.
    private static final class Lock {

        final Map<ItemId, Integer> items = new HashMap<>();
        final Map<String, Integer> fluids = new HashMap<>();

        Lock(SingleRecipeCheck check) {
            NBTTagCompound tag = check.writeToNBT();
            GTUtility.streamCompounds(tag.getTagList("itemCost", Constants.NBT.TAG_COMPOUND))
                .forEach(entry -> items.put(ItemId.create(entry.getCompoundTag("id")), entry.getInteger("count")));
            GTUtility.streamCompounds(tag.getTagList("fluidCost", Constants.NBT.TAG_COMPOUND))
                .forEach(entry -> fluids.put(entry.getString("id"), entry.getInteger("count")));
        }
    }

    private static Inventory match(GTRecipe recipe, SingleRecipeCheck check, FluidStack[] fluids, ItemStack[] items) {
        Inventory inv = new Inventory(items, fluids);
        Lock lock = check == null ? null : LOCKS.computeIfAbsent(check, Lock::new);
        GTRecipe.RecipeItemInput[] inputs = recipe.getCachedCombinedItemInputs();
        if (inputs.length != 0) {
            ItemData[] data = new ItemData[inv.items.length];
            for (int i = 0; i < data.length; i++) {
                if (inv.stock[i] < 0) continue;
                data[i] = GTOreDictUnificator.getAssociation(items[i]);
                if (lock != null) {
                    ItemId key = ItemId.createNoCopy(items[i]);
                    inv.restrict(i, key, lock.items.get(key));
                }
            }
            for (GTRecipe.RecipeItemInput input : inputs) {
                int chance = recipe.mInputChances == null || input.inputAmount == 0 ? ALWAYS
                    : (int) Math.round(ALWAYS * input.chanceWeightedAmount / input.inputAmount);
                int[] slots = inv.slots(
                    0,
                    data.length,
                    i -> input.matchesRecipe(data[i], items[i])
                        && (input.inputAmount == 0 || chance < ALWAYS || inv.hasPositiveCost(i)));
                inv.add(chance, new Option(input.inputAmount, slots));
            }
        }
        if (recipe.mFluidInputs != null && recipe.mFluidInputs.length != 0) {
            int offset = inv.items.length;
            for (int i = 0; i < recipe.mFluidInputs.length; i++) {
                FluidStack primary = recipe.mFluidInputs[i];
                if (primary == null || primary.amount <= 0) continue; // DTPF ignores zero-sized fluid inputs.
                FluidStack[] alternatives = recipe.mAltFluidInputs != null && i < recipe.mAltFluidInputs.length
                    && recipe.mAltFluidInputs[i] != null ? recipe.mAltFluidInputs[i] : new FluidStack[] { primary };
                int chance = recipe.mFluidInputChances != null && i < recipe.mFluidInputChances.length
                    ? recipe.mFluidInputChances[i]
                    : ALWAYS;
                List<Option> choices = new ArrayList<>();
                // Old chance locks can omit a fluid completely. In that case the recipe still requires its full
                // quantity for reservation. Where a choice was recorded only that fluid may be used.
                boolean enforceLock = lock != null && (chance >= ALWAYS || Arrays.stream(alternatives)
                    .anyMatch(
                        alt -> alt != null && lock.fluids.containsKey(
                            alt.getFluid()
                                .getName())));
                for (FluidStack alt : alternatives) {
                    if (alt == null || alt.amount <= 0) continue;
                    if (enforceLock && !lock.fluids.containsKey(
                        alt.getFluid()
                            .getName()))
                        continue;
                    int[] slots = inv.slots(offset, inv.stock.length, j -> alt.isFluidEqual(fluids[j - offset]));
                    if (slots.length > 0) choices.add(new Option(alt.amount, slots));
                }
                inv.add(chance, choices.toArray(new Option[0]));
            }
        }
        return inv;
    }

    /** An item may span several compatible stacks. A fluid slot must choose a single alternative. */
    record Option(long amount, int... slots) {

        long available(int[] stock) {
            long total = 0;
            for (int slot : slots) total += stock[slot];
            return total;
        }
    }

    private record Cost(int chance, Option[] options, int candidates) {}

    static final class Inventory {

        final ItemStack[] items;
        final FluidStack[] fluids;
        final int[] stock;
        private final List<Cost> costs = new ArrayList<>();
        private Map<ItemId, Integer> limits;
        private ItemId[] keys;

        Inventory(ItemStack[] items, FluidStack[] fluids) {
            this.items = items == null ? new ItemStack[0] : items;
            this.fluids = fluids == null ? new FluidStack[0] : fluids;
            stock = new int[this.items.length + this.fluids.length];
            // A zero-size selector is valid, an absent slot or a duplicate reference is not.
            Arrays.fill(stock, -1);
            IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
            for (int i = 0; i < this.items.length; i++) {
                if (items[i] != null && seen.put(items[i], true) == null) stock[i] = items[i].stackSize;
            }
            for (int i = 0; i < this.fluids.length; i++) {
                if (fluids[i] != null && seen.put(fluids[i], true) == null)
                    stock[this.items.length + i] = fluids[i].amount;
            }
        }

        void restrict(int slot, ItemId key, Integer cost) {
            if (cost == null) {
                stock[slot] = -1;
                return;
            }
            if (limits == null) {
                limits = new HashMap<>();
                keys = new ItemId[items.length];
            }
            keys[slot] = key;
            limits.put(key, cost);
        }

        private boolean hasPositiveCost(int slot) {
            return limits == null || limits.get(keys[slot]) > 0;
        }

        int[] slots(int start, int end, IntPredicate matches) {
            return IntStream.range(start, end)
                .filter(i -> stock[i] >= 0 && matches.test(i))
                .toArray();
        }

        void add(int chance, Option... options) {
            int candidates = 0;
            for (Option option : options) candidates += option.slots.length;
            costs.add(new Cost(chance, options, candidates));
        }

        int maxParallel(int limit) {
            for (Cost cost : costs) {
                long best = 0;
                for (Option option : cost.options) {
                    if (option.slots.length == 0 || option.amount < 0) continue;
                    best = Math.max(best, option.amount == 0 ? limit : option.available(stock) / option.amount);
                }
                limit = (int) Math.min(limit, best);
                if (limit <= 0) return 0;
            }
            if (reserve(limit, null, false)) return limit;
            int low = 0;
            while (low + 1 < limit) {
                int mid = low + (limit - low) / 2;
                if (reserve(mid, null, false)) low = mid;
                else limit = mid;
            }
            return low;
        }

        Plan plan(int parallel, boolean roll) {
            Plan result = new Plan(items, fluids);
            return reserve(parallel, result, roll) ? result : null;
        }

        private boolean reserve(int parallel, Plan plan, boolean roll) {
            int[] remaining = stock.clone();
            if (limits != null) {
                Map<ItemId, Long> budgets = new HashMap<>();
                limits.forEach((key, cost) -> budgets.put(key, (long) cost * parallel));
                for (int i = 0; i < keys.length; i++) {
                    if (keys[i] == null || limits.get(keys[i]) <= 0) continue;
                    long cap = budgets.get(keys[i]);
                    remaining[i] = (int) Math.min(remaining[i], cap);
                    budgets.put(keys[i], cap - remaining[i]);
                }
            }
            // Give narrow matches priority over ore-dictionary and alternative inputs sharing those stacks.
            costs.sort(Comparator.comparingInt(Cost::candidates));
            for (Cost cost : costs) {
                Option best = null;
                double ratio = 0;
                for (Option option : cost.options) {
                    if (option.amount < 0) continue;
                    long available = 0;
                    for (int slot : option.slots) {
                        if (remaining[slot] < 0) continue;
                        if (option.amount == 0) {
                            if (plan != null) plan.include(slot, 0);
                            best = option;
                            break;
                        }
                        available += remaining[slot];
                    }
                    if (option.amount == 0 || available / option.amount < parallel) continue;
                    double capacity = (double) available / option.amount;
                    if (capacity > ratio) {
                        best = option;
                        ratio = capacity;
                    }
                }
                if (best == null) return false;
                if (best.amount == 0) continue;
                // The division check above bounds both products by the total available across int-sized slots.
                long reserved = best.amount * parallel;
                long debit = reserved;
                if (roll && cost.chance < ALWAYS) {
                    debit = cost.chance <= 0 ? 0
                        : best.amount * ParallelHelper.calculateIntegralChancedOutputMultiplier(cost.chance, parallel);
                }
                for (int slot : best.slots) {
                    if (remaining[slot] <= 0) continue;
                    int take = (int) Math.min(remaining[slot], reserved);
                    remaining[slot] -= take;
                    reserved -= take;
                    int paid = (int) Math.min(debit, take);
                    if (plan != null) plan.include(slot, paid);
                    debit -= paid;
                    if (reserved == 0) break;
                }
            }
            return true;
        }
    }

    /** One-shot debit for the server tick. Validate all reserved slots before changing any of them. */
    public static final class Plan {

        private final ItemStack[] items;
        private final FluidStack[] fluids;
        private final Object[] references;
        private final Object[] snapshots;
        private final int[] debits;
        private boolean committed;

        private Plan(ItemStack[] items, FluidStack[] fluids) {
            this.items = items;
            this.fluids = fluids;
            references = new Object[items.length + fluids.length];
            snapshots = new Object[references.length];
            debits = new int[references.length];
        }

        private void include(int slot, int amount) {
            debits[slot] += amount;
            if (references[slot] != null) return;
            if (slot < items.length) {
                references[slot] = items[slot];
                snapshots[slot] = items[slot].copy();
            } else {
                FluidStack fluid = fluids[slot - items.length];
                references[slot] = fluid;
                snapshots[slot] = fluid.copy();
            }
        }

        public boolean valid() {
            if (committed) return false;
            for (int i = 0; i < references.length; i++) {
                if (snapshots[i] instanceof ItemStack item) {
                    if (items[i] != references[i] || !ItemStack.areItemStacksEqual(item, items[i])) return false;
                } else if (snapshots[i] instanceof FluidStack fluid) {
                    FluidStack live = fluids[i - items.length];
                    if (live != references[i] || !fluid.isFluidStackIdentical(live)) return false;
                }
            }
            return true;
        }

        public boolean commit() {
            if (!valid()) return false;
            committed = true;
            for (int i = 0; i < debits.length; i++) {
                if (debits[i] == 0) continue;
                if (i < items.length) items[i].stackSize -= debits[i];
                else fluids[i - items.length].amount -= debits[i];
            }
            return true;
        }
    }
}
