package com.MessTech.common.machine.AIC.assembly;

import static kubatech.loaders.ArcFurnaceLoader.ARC_FURNACE_ELECTRODE;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.MessTech.common.items.MTItemProcessingModule;
import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;
import com.MessTech.common.machine.hatch.MTProcessingModuleHatch;

import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.Materials;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.OverclockCalculator;
import kubatech.loaders.ArcFurnaceElectrode;

/** Live costs are independent of the published AE input and output contract. */
public final class AssemblyRun {

    private record Arc(Configuration source, long quantity, GTRecipe recipe, long operations, int parallel,
        long voltage) {}

    private final List<Arc> arcs = new ArrayList<>();
    public final AssemblyUpkeep.Demand upkeep = new AssemblyUpkeep.Demand();
    public final AssemblyResources roundItems = new AssemblyResources();
    public final BigInteger energy;

    public AssemblyRun(AssemblyWorkflow.Compiled compiled, Map<Configuration, Long> installed,
        Map<Configuration, Integer> infinity, long voltage, AssemblyResources inputs) {
        BigDecimal total = BigDecimal.ZERO;
        var charged = new HashSet<Configuration>();
        for (int i = 0; i < compiled.steps()
            .size(); i++) {
            var step = compiled.steps()
                .get(i);
            Configuration source = AssemblyMachineCatalog.resolve(step.module())
                .identity();
            long quantity = installed.getOrDefault(source, 0L);
            if (quantity <= 0) throw new IllegalArgumentException("modules");
            GTRecipe recipe = step.resolve();
            long operations = compiled.operations()
                .get(i);
            var value = MTItemProcessingModule.isDebug(step.module()) ? null
                : AssemblyProfile.evaluate(
                    source,
                    installed,
                    step.pool(),
                    recipe,
                    voltage,
                    inputs,
                    infinity.getOrDefault(source, 1));
            if (value == null) {
                total = total.add(
                    BigDecimal.valueOf((long) recipe.mEUt * recipe.mDuration)
                        .multiply(BigDecimal.valueOf(operations)));
                continue;
            }
            double cost = value.cost(recipe, voltage);
            if (!(cost > 0) || !Double.isFinite(cost)) throw new ArithmeticException("cost");
            if (value.hosts == 0) cost /= AssemblyGodforge.speed(BigInteger.valueOf(quantity))
                .doubleValue();
            total = total.add(
                BigDecimal.valueOf(cost)
                    .multiply(BigDecimal.valueOf(operations)));
            if (value.roundItem != null && charged.add(source))
                roundItems.add(AEItemStack.create(value.roundItem), quantity);
            if (value.electrode != null)
                arcs.add(new Arc(source, quantity, recipe, operations, (int) value.parallel, voltage));
            for (var fluid : value.upkeep) {
                String key = value.hosts > 0 ? "godforge/" + value.hostProfile
                    : source.controller()
                        .getItemDamage() + "/"
                        + source.profile()
                        + "/"
                        + source.selection();
                upkeep.add(
                    key,
                    AEFluidStack.create(fluid),
                    value.period,
                    Math.multiplyExact(value.hosts > 0 ? value.hosts : quantity, fluid.amount),
                    value.reserve);
            }
        }
        energy = total.setScale(0, RoundingMode.CEILING)
            .toBigIntegerExact();
    }

    /** Save the sampled batch cost once. Neither pauses nor reloads can reroll it. */
    public Completion completion(long count) {
        Completion result = new Completion();
        for (var arc : arcs) {
            var electrode = ArcFurnaceElectrode.getByStack(
                AssemblyParts.part(arc.source)
                    .getItemStack());
            long power = electrode == ArcFurnaceElectrode.InfinityElectrode ? Long.MAX_VALUE : arc.voltage;
            var calculator = new OverclockCalculator().setEUt(power)
                .setRecipeEUt(arc.recipe.mEUt)
                .setDuration(arc.recipe.mDuration)
                .setDurationModifier(1d / electrode.speedModifier)
                .setEUtDiscount(electrode.euModifier)
                .setMaxTierSkips(0)
                .setAmperageOC(true)
                .setMaxOverclocks((int) GTUtility.log4(Math.max(1, arc.voltage / Math.max(32, arc.recipe.mEUt))))
                .setDurationDecreasePerOC(electrode.OCSpeedFactor)
                .setEUtIncreasePerOC(electrode.OCPowerFactor)
                .setParallel(arc.parallel);
            // ParallelHelper expands the native limit for sub-tick OCs before adding batch-mode work.
            int subTick = GTUtility.safeInt((long) (arc.parallel * calculator.calculateMultiplierUnderOneTick()), 0);
            long perRecipe = (long) Math.ceil(arc.recipe.mEUt * electrode.euModifier);
            int limit = (int) Math.min(subTick, power / perRecipe);
            if (limit <= 0) throw new IllegalArgumentException("voltage");
            double jobs = (double) count * arc.operations;
            calculator.setCurrentParallel((int) Math.min(jobs, limit))
                .calculate();
            double batches = jobs / calculator.getCurrentParallel();
            int damage = (int) Math.min(electrode.durability, batches);
            if (ThreadLocalRandom.current()
                .nextInt(100) < (batches - Math.floor(batches)) * 100) damage++;
            if (electrode == ArcFurnaceElectrode.YBCOElectrode) damage *= 1 + calculator.getPerformedOverclocks();
            result.wear.merge(arc.source, new ElectrodeWear(arc.quantity, damage), ElectrodeWear::combine);
        }
        return result;
    }

    /** One cost per installed copy. Repeated steps add wear to the same set of copies. */
    record ElectrodeWear(long quantity, int damage) {

        ElectrodeWear combine(ElectrodeWear other) {
            if (quantity != other.quantity) throw new IllegalArgumentException("Inconsistent arc furnace quantity");
            return new ElectrodeWear(quantity, Math.addExact(damage, other.damage));
        }

        boolean matches(long installed) {
            // Older running jobs recorded only the configuration and damage, using a one-copy icon for every group.
            return installed > 0 && (quantity == 0 || installed == quantity);
        }

        void write(NBTTagCompound tag) {
            if (quantity > 0) tag.setLong("requiredQuantity", quantity);
            tag.setInteger("damage", damage);
        }

        static ElectrodeWear read(NBTTagCompound tag) {
            return new ElectrodeWear(tag.getLong("requiredQuantity"), tag.getInteger("damage"));
        }
    }

    public static final class Completion {

        private final Map<Configuration, ElectrodeWear> wear = new LinkedHashMap<>();

        public boolean ready(Map<Configuration, Long> installed) {
            for (var entry : wear.entrySet()) {
                if (!entry.getValue()
                    .matches(installed.getOrDefault(entry.getKey(), 0L))) return false;
            }
            return true;
        }

        public boolean empty() {
            return wear.isEmpty();
        }

        public NBTTagList write() {
            NBTTagList list = new NBTTagList();
            wear.forEach((source, cost) -> {
                NBTTagCompound tag = MTItemProcessingModule.create(source, 1)
                    .writeToNBT(new NBTTagCompound());
                cost.write(tag);
                list.appendTag(tag);
            });
            return list;
        }

        public static Completion read(NBTTagList list) {
            Completion result = new Completion();
            for (int i = 0; i < list.tagCount(); i++) {
                var tag = list.getCompoundTagAt(i);
                var source = AssemblyMachineCatalog.resolve(ItemStack.loadItemStackFromNBT(tag));
                if (source == null) throw new IllegalArgumentException("Invalid arc furnace snapshot");
                result.wear.put(source.identity(), ElectrodeWear.read(tag));
            }
            return result;
        }

        /** Resolve actual hatch slots again before releasing outputs. A packed group wears uniformly. */
        public boolean finish(List<MTProcessingModuleHatch> hatches, Predicate<AssemblyResources> payment) {
            if (empty()) return true;
            Map<Configuration, Long> installed = new LinkedHashMap<>();
            List<Runnable> changes = new ArrayList<>();
            for (var hatch : hatches) {
                if (!hatch.isValid()) continue;
                for (int i = 0; i < hatch.getSizeInventory(); i++) {
                    ItemStack stack = hatch.getStackInSlot(i);
                    Configuration actual = AssemblyMachineCatalog.resolve(stack);
                    if (actual == null) continue;
                    Configuration source = actual.identity();
                    ElectrodeWear cost = wear.get(source);
                    if (cost == null) continue;
                    long previous = installed.getOrDefault(source, 0L);
                    long quantity = MTItemProcessingModule.quantity(stack);
                    if (quantity > Long.MAX_VALUE - previous) return false;
                    installed.put(source, previous + quantity);
                    changes.add(() -> {
                        apply(stack, actual, cost.damage(), payment);
                        hatch.markDirty();
                    });
                }
            }
            // Another lane may have exhausted an electrode since the upkeep check. Check the live total for every
            // source before spending dust or changing any module. Added copies must not inherit an older job's wear.
            if (!ready(installed)) return false;
            changes.forEach(Runnable::run);
            wear.clear();
            return true;
        }

        private static void apply(ItemStack stack, Configuration source, int damage,
            Predicate<AssemblyResources> payment) {
            var part = AssemblyParts.part(source);
            var electrode = part.getItemStack()
                .copy();
            var type = ArcFurnaceElectrode.getByStack(electrode);
            var tag = stack.getTagCompound()
                .getCompoundTag("assembly");
            ItemStack dust = switch (type) {
                case NeutroniumNaniteElectrode -> Materials.Neutronium.getDust(1);
                case TranscendentNaniteElectrode -> Materials.TranscendentMetal.getDust(1);
                case UniversiumNaniteElectrode -> Materials.Universium.getDust(1);
                default -> null;
            };
            if (dust != null) {
                AssemblyResources cost = new AssemblyResources();
                cost.add(AEItemStack.create(dust), MTItemProcessingModule.quantity(stack));
                if (payment.test(cost)) damage = switch (type) {
                    case NeutroniumNaniteElectrode -> ThreadLocalRandom.current()
                        .nextInt(100) < 70 ? 0 : damage;
                    case TranscendentNaniteElectrode -> -1;
                    default -> -1000;
                };
            }
            AssemblyResources bill = source.materials()
                .copy();
            bill.add(part, -1);
            if (!ARC_FURNACE_ELECTRODE.damageElectrode(electrode, damage)) {
                bill.add(AEItemStack.create(electrode), 1);
                if (type == ArcFurnaceElectrode.InfinityElectrode) tag.setInteger(
                    "infinityTargetParallel",
                    (int) Math.min(Integer.MAX_VALUE, 2L * Math.max(1, tag.getInteger("infinityTargetParallel"))));
            }
            tag.setTag("materials", bill.write());
        }
    }
}
