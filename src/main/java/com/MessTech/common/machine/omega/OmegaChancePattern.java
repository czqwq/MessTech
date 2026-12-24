package com.MessTech.common.machine.omega;

import static com.MessTech.common.machine.omega.OmegaStockingHatches.PH;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.init.MessTech;

import appeng.api.storage.data.IAEStack;
import cpw.mods.fml.common.Loader;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.common.tileentities.machines.IDualInputInventory;

/** Bridges each Beam Craft roll to the optional Programmable Hatches chance-pattern controller. */
public final class OmegaChancePattern {

    private static final Runnable NO_CHANGE = () -> {};
    private static final ClassValue<Method> GET_DUAL = new ClassValue<>() {

        @Override
        protected Method computeValue(Class<?> type) {
            try {
                return type.getMethod("getDual");
            } catch (NoSuchMethodException | LinkageError | SecurityException ignored) {
                return null;
            }
        }
    };

    private final IDualInputInventory buffer;
    private final Object chance;
    private final List<IAEStack<?>> before;

    private OmegaChancePattern(IDualInputInventory buffer, Object chance, List<IAEStack<?>> before) {
        this.buffer = buffer;
        this.chance = chance;
        this.before = before;
    }

    /** A single-side mirror caches its chosen buffer for this GT window. Asking the master again can pick another. */
    @Nullable
    public static IDualInputInventory mirrorInventory(Object mirror) {
        Class<?> type = mirror.getClass();
        if (!OmegaStockingHatches.BUS.equals(type.getName()) && !OmegaStockingHatches.HATCH.equals(type.getName()))
            return null;
        Hooks hooks = Hooks.INSTANCE;
        if (hooks == null) return null;
        Method getter = GET_DUAL.get(type);
        if (getter == null) return null;
        try {
            Object slot = getter.invoke(mirror);
            if (slot instanceof IDualInputInventory inventory && hooks.buffer.isInstance(slot)
                && hooks.chance.get(slot) != null) return inventory;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            MessTech.LOG.warn("Could not read the Omega Beam Craft mirror's chance pattern", e);
        }
        return null;
    }

    @FunctionalInterface
    public interface Match {

        boolean tryBatch(@Nullable IDualInputInventory source, ItemStack[] items, FluidStack[] fluids);
    }

    /** PH appends the hatch's shared stock to every buffer, but excludes it from chanceContents(). */
    @Nullable
    public static Sources separateShared(IDualInputInventory slot, ItemStack[] items, FluidStack[] fluids) {
        Hooks hooks = Hooks.INSTANCE;
        if (hooks == null || !hooks.buffer.isInstance(slot)) return null;
        try {
            if (hooks.chance.get(slot) == null) return null;
        } catch (IllegalAccessException | LinkageError | RuntimeException e) {
            MessTech.LOG.warn("Could not read the Omega Beam Craft buffer's chance pattern", e);
            return null;
        }
        Set<?> shared = hooks.sharedStacks(slot);
        if (shared.isEmpty()) return null;
        Sources sources = new Sources();
        sources.add(slot, Arrays.asList(items), shared);
        sources.add(slot, Arrays.asList(fluids), shared);
        return sources;
    }

    /** Keep one rolled batch attributable to one pattern, even when both sides appear as ordinary hatches. */
    public static final class Sources {

        private final Map<Object, IDualInputInventory> owners = new IdentityHashMap<>();
        private final List<IDualInputInventory> buffers = new ArrayList<>();

        public void addMirror(IDualInputInventory buffer, List<?> stacks) {
            add(buffer, stacks, Hooks.INSTANCE.sharedStacks(buffer));
        }

        void add(IDualInputInventory buffer, List<?> stacks, Set<?> shared) {
            if (buffers.stream()
                .noneMatch(existing -> existing == buffer)) buffers.add(buffer);
            for (Object stack : stacks) if (stack != null && !shared.contains(stack)) owners.put(stack, buffer);
        }

        /** The controller has already filtered by color, input separation and acceptable fluid tags. */
        public boolean match(GTRecipe recipe, ItemStack[] items, FluidStack[] fluids, Match attempt) {
            for (IDualInputInventory source : buffers) {
                Set<Object> selected = Collections.newSetFromMap(new IdentityHashMap<>());
                boolean usesPattern = false;
                for (GTRecipe.RecipeItemInput cost : recipe.getCachedCombinedItemInputs()) {
                    usesPattern |= include(
                        source,
                        items,
                        stack -> cost.matchesRecipe(GTOreDictUnificator.getAssociation(stack), stack),
                        selected);
                }
                for (FluidStack fluid : fluids) {
                    if (!selected.contains(fluid))
                        usesPattern |= include(source, fluids, fluid::isFluidEqual, selected);
                }
                if (usesPattern && attempt.tryBatch(
                    source,
                    Arrays.stream(items)
                        .filter(selected::contains)
                        .toArray(ItemStack[]::new),
                    Arrays.stream(fluids)
                        .filter(selected::contains)
                        .toArray(FluidStack[]::new)))
                    return true;
            }
            return attempt.tryBatch(
                null,
                Arrays.stream(items)
                    .filter(s -> !owners.containsKey(s))
                    .toArray(ItemStack[]::new),
                Arrays.stream(fluids)
                    .filter(s -> !owners.containsKey(s))
                    .toArray(FluidStack[]::new));
        }

        // Adding more of a pattern ingredient from ordinary stock would teach PH a smaller per-run refill.
        // Ordinary hatches can still supply an entirely different ingredient, e.g. fluid for an item mirror.
        <T> boolean include(IDualInputInventory source, T[] stacks, Predicate<T> matches, Set<Object> selected) {
            boolean provided = false;
            for (T stack : stacks) {
                if (owners.get(stack) == source && matches.test(stack)) {
                    selected.add(stack);
                    provided = true;
                }
            }
            if (!provided) {
                for (T stack : stacks) {
                    if (!owners.containsKey(stack) && matches.test(stack)) selected.add(stack);
                }
            }
            return provided;
        }
    }

    /** Snapshot only the pattern's own inputs. The arrays presented to GT can contain extra shared stock. */
    @Nullable
    public static OmegaChancePattern capture(@Nullable IDualInputInventory slot) {
        if (slot == null) return null;
        Hooks hooks = Hooks.INSTANCE;
        if (hooks == null || !hooks.buffer.isInstance(slot)) return null;
        try {
            Object chance = hooks.chance.get(slot);
            return chance == null ? null : new OmegaChancePattern(slot, chance, hooks.contents(slot));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            MessTech.LOG.warn("Could not read the Omega Beam Craft chance pattern", e);
            return null;
        }
    }

    /**
     * Call immediately after consuming the recipe, before another worker can touch this buffer. Only run the
     * returned action after every input hatch has settled successfully, even when both output arrays are empty.
     */
    public Runnable consumed(MTEMultiBlockBase machine, GTRecipe recipe, int parallel, ItemStack[] items,
        FluidStack[] fluids) {
        try {
            return pendingReport(
                before,
                Hooks.INSTANCE.contents(buffer),
                parallel,
                items,
                fluids,
                roll -> settle(machine, recipe, roll));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            MessTech.LOG.warn("Could not read the Omega Beam Craft chance pattern consumption", e);
            return NO_CHANGE;
        }
    }

    record Roll(List<IAEStack<?>> used, int parallel, ItemStack[] items, FluidStack[] fluids) {}

    /** PH groups each buffer snapshot by AE type. Only a decrease in that buffer belongs to this pattern. */
    static Runnable pendingReport(List<IAEStack<?>> before, List<IAEStack<?>> after, int parallel, ItemStack[] items,
        FluidStack[] fluids, Consumer<Roll> publish) {
        List<IAEStack<?>> used = new ArrayList<>();
        for (IAEStack<?> stack : before) {
            long amount = stack.getStackSize();
            for (IAEStack<?> remaining : after) {
                if (remaining.isItem() == stack.isItem() && remaining.isSameType(stack)) {
                    amount -= remaining.getStackSize();
                    break;
                }
            }
            if (amount <= 0) continue;
            IAEStack<?> delta = stack.copy();
            delta.setStackSize(amount);
            used.add(delta);
        }
        if (used.isEmpty()) return NO_CHANGE;
        return new Runnable() {

            private boolean settled;

            @Override
            public void run() {
                if (settled) return;
                settled = true;
                publish.accept(new Roll(used, parallel, items, fluids));
            }
        };
    }

    private void settle(MTEMultiBlockBase machine, GTRecipe recipe, Roll roll) {
        Hooks hooks = Hooks.INSTANCE;
        ItemStack[] previousItems = machine.mOutputItems;
        FluidStack[] previousFluids = machine.mOutputFluids;
        try {
            if (hooks.chance.get(buffer) != chance) return;
            hooks.onConsumed.invoke(chance, roll.used, roll.parallel);
            hooks.lastRecipe.set(chance, recipe);
            hooks.lastChanceMult.setDouble(chance, 1D);
            // ChanceTracker.settle reads GT's two controller fields synchronously. Expose just this worker's
            // rolled products for that call and leave ownership (including any future output retry) with the task.
            machine.mOutputItems = roll.items;
            machine.mOutputFluids = roll.fluids;
            hooks.settle.invoke(null, machine, buffer);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            MessTech.LOG.warn("Could not settle the Omega Beam Craft chance pattern", e);
        } finally {
            machine.mOutputItems = previousItems;
            machine.mOutputFluids = previousFluids;
        }
    }

    /** Identify the actual shared slot objects without switching PH's upgrades off or reselecting a buffer. */
    record SharedSlots(Method hatch, Field shared, Method items, Method fluids) {

        @Nullable
        static SharedSlots load(Class<?> buffer) {
            try {
                Method hatch = buffer.getMethod("hatch");
                Field shared = hatch.getReturnType()
                    .getField("shared");
                Class<?> type = shared.getType();
                return new SharedSlots(hatch, shared, type.getMethod("getItems"), type.getMethod("getFluid"));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                // Other versions may lack the shared inventory upgrade but still support chance patterns.
                return null;
            }
        }

        Set<Object> read(IDualInputInventory slot) throws ReflectiveOperationException {
            Object inventory = shared.get(hatch.invoke(slot));
            Set<Object> stacks = Collections.newSetFromMap(new IdentityHashMap<>());
            Collections.addAll(stacks, (Object[]) items.invoke(inventory));
            Collections.addAll(stacks, (Object[]) fluids.invoke(inventory));
            return stacks;
        }
    }

    /** Keep PH's global begin/visit/end tracking private to its normal, single-recipe GT path. */
    private record Hooks(Class<?> buffer, Field chance, Method contents, Method onConsumed, Field lastRecipe,
        Field lastChanceMult, Method settle, SharedSlots shared) {

        private static final Hooks INSTANCE = load();

        @Nullable
        private static Hooks load() {
            if (!Loader.isModLoaded("programmablehatches")) return null;
            try {
                ClassLoader loader = OmegaChancePattern.class.getClassLoader();
                Class<?> tracker = Class.forName(PH + "chance.ChanceTracker", false, loader);
                Class<?> buffer = Class.forName(PH + "BufferedDualInputHatch$DualInvBuffer", false, loader);
                Field chance = buffer.getField("chance");
                Class<?> data = chance.getType();
                return new Hooks(
                    buffer,
                    chance,
                    buffer.getMethod("chanceContents"),
                    data.getMethod("onConsumed", List.class, int.class),
                    data.getField("lastRecipe"),
                    data.getField("lastChanceMult"),
                    tracker.getMethod("settle", MTEMultiBlockBase.class, Object.class),
                    SharedSlots.load(buffer));
            } catch (ClassNotFoundException ignored) {
                // Older Programmable Hatches versions have no chance patterns.
                return null;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                MessTech.LOG.warn("Cannot enable optional Programmable Hatches chance patterns for Omega", e);
                return null;
            }
        }

        private Set<?> sharedStacks(IDualInputInventory slot) {
            if (shared != null) {
                try {
                    return shared.read(slot);
                } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                    MessTech.LOG.warn("Could not identify shared Omega Beam Craft pattern inputs", e);
                }
            }
            return Collections.emptySet();
        }

        @SuppressWarnings("unchecked")
        private List<IAEStack<?>> contents(IDualInputInventory slot) throws ReflectiveOperationException {
            return (List<IAEStack<?>>) contents.invoke(slot);
        }
    }
}
