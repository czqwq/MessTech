package com.MessTech.common.machine.AIC.assembly;

import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;

import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.Materials;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.metadata.CentrifugeRecipeKey;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.multi.MTESpinmatron;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitBase;
import gtPlusPlus.core.fluids.GTPPFluids;
import gtPlusPlus.xmod.thermalfoundation.fluid.TFFluids;
import kubatech.loaders.ArcFurnaceElectrode;
import kubatech.tileentity.gregtech.multiblock.MTEIndustrialArcFurnace;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;

/** A fresh evaluation for one step, never retained in the recipe cache. */
final class AssemblyProfile {

    long parallel = 1;
    double euMultiplier = 1;
    double timeMultiplier = 1;
    double timeDivisor = 2;
    double powerMultiplier = 4;
    int maximumRecipeTier = -1;
    int maximumOverclocks = -1;
    int perfectOverclocks;
    int compressionTier;
    long heat;
    boolean requiresHeat;
    double heatDiscount;
    int period = 20;
    int reserve = 1;
    long hosts;
    int hostProfile;
    FluidStack[] upkeep = new FluidStack[0];
    ItemStack roundItem;
    ArcFurnaceElectrode electrode;

    void set(long parallel, double eu, double time) {
        this.parallel = parallel;
        euMultiplier = eu;
        timeMultiplier = time;
    }

    void discount(long operatingHeat, int required, double factor) {
        long excess = Math.max(0, operatingHeat - required);
        euMultiplier *= Math.pow(factor, excess / 900);
        perfectOverclocks = (int) Math.min(Integer.MAX_VALUE, excess / 1800);
    }

    static AssemblyProfile evaluate(Configuration source, Map<Configuration, Long> installed, String name,
        GTRecipe recipe, long voltage, AssemblyResources inputs, int infinity) {
        var machine = source.machine();
        String type = machine.getClass()
            .getSimpleName();
        RecipeMap<?> pool = RecipeMap.ALL_RECIPE_MAPS.get(name);
        int required = AssemblyRecipeConditions.requiredHeat(pool, type, recipe);
        if (machine instanceof MTEBaseModule)
            return AssemblyGodforge.bind(source, installed, recipe, voltage, required);
        var adapter = AssemblyMachineAdapter.find(machine);
        if (adapter != null) {
            try {
                return adapter.evaluate(source, pool, recipe, voltage, inputs, required);
            } catch (LinkageError incompatible) {
                throw new IllegalArgumentException("TST", incompatible);
            }
        }
        AssemblyProfile value = new AssemblyProfile();
        if (machine instanceof MTEPurificationUnitBase<?>) {
            value.timeDivisor = 4;
        } else if (machine instanceof MTESpinmatron) {
            long score = AssemblyParts.score(source);
            boolean boost = inputs.amount(AEFluidStack.create(Materials.BiocatalyzedPropulsionFluid.getFluid(1))) > 0;
            boolean heavy = recipe.getMetadataOrDefault(CentrifugeRecipeKey.INSTANCE, false);
            if (score <= 0 || heavy && (source.profile() < 3 || !boost)) throw new IllegalArgumentException("heavy");
            int difference = GTUtility.getTier(voltage) - GTUtility.getTier(recipe.mEUt);
            value.set(
                Math.max(1, score * (boost ? 5 : 4) / (heavy ? 32 : 1)),
                heavy ? 11.2 : 0.7,
                !heavy && difference >= 3 ? 0.25 : 1d / 3);
            value.maximumOverclocks = Math.max(0, difference + 1);
            int amount = Math.max(1, GTUtility.getTier(recipe.mEUt)) * 10;
            value.upkeep = new FluidStack[] { boost ? Materials.BiocatalyzedPropulsionFluid.getFluid(amount)
                : new FluidStack(GTPPFluids.Kerosene, amount) };
            value.reserve = 5;
        } else if (machine instanceof MTEIndustrialArcFurnace) {
            var electrode = ArcFurnaceElectrode.getByStack(
                AssemblyParts.part(source)
                    .getItemStack());
            if (electrode != ArcFurnaceElectrode.InfinityElectrode && recipe.mEUt * electrode.euModifier > voltage)
                throw new IllegalArgumentException("voltage");
            value.electrode = electrode;
            value.set(
                electrode == ArcFurnaceElectrode.InfinityElectrode ? infinity : electrode.parallelLimit,
                electrode.euModifier,
                1d / electrode.speedModifier);
            value.timeDivisor = electrode.OCSpeedFactor;
            value.powerMultiplier = electrode.OCPowerFactor;
        } else switch (type) {
            case "MTECryogenicFreezer" -> {
                value.set(16, 0.9, 1d / 3);
                value.upkeep = new FluidStack[] { new FluidStack(TFFluids.fluidCryotheum, 10) };
            }
            case "MTEAdvEBF", "MTEExothermicHearth" -> {
                boolean hearth = type.equals("MTEExothermicHearth");
                if (hearth) value.parallel = 512;
                else value.set(8, 0.9, 1d / 2.2);
                if (source.heat() <= 0) throw new IllegalArgumentException("heat");
                value.discount(source.heat(), required, 0.95);
                value.upkeep = new FluidStack[] { new FluidStack(TFFluids.fluidPyrotheum, hearth ? 500 : 10) };
            }
            case "MTEEndothermicFridge" -> {
                value.set(256, 1, 2d / 3);
                if (source.materials()
                    .amount(AEItemStack.create(new ItemStack(GregTechAPI.sBlockCasings8, 1, 14))) > 0) {
                    value.perfectOverclocks = 3;
                    value.upkeep = new FluidStack[] { Materials.Eternity.getMolten(20) };
                }
            }
            default -> {
                return null;
            }
        }
        return value;
    }

    /** BottledChaosOverclock.calculateNormalizedDuration, wireless mode, expressed directly in EU. */
    double cost(GTRecipe recipe, long voltage) {
        if (parallel <= 0 || voltage <= 0
            || !(timeMultiplier > 0)
            || !(euMultiplier > 0)
            || !(powerMultiplier >= 1)
            || !(timeDivisor >= 1)) throw new IllegalArgumentException("profile");
        long tier = 1;
        int bonus = 0;
        while (tier <= parallel / 4) {
            tier *= 4;
            bonus++;
        }
        double power = recipe.mEUt * euMultiplier * (parallel == tier ? 1 : parallel / (tier * 4d));
        double work = recipe.mDuration * timeMultiplier;
        if (!(power > 0) || !Double.isFinite(power) || !Double.isFinite(work)) throw new ArithmeticException("power");
        if (powerMultiplier == 1) return power * work;
        power = Math.ceil(power);
        while (power > voltage) {
            power = Math.ceil(power / powerMultiplier);
            work *= timeDivisor;
        }
        long perfect = timeDivisor >= powerMultiplier && timeDivisor >= 4 ? 0 : (long) perfectOverclocks + bonus;
        for (int i = 0; maximumOverclocks < 0 || i < (long) maximumOverclocks + bonus; i++) {
            double next = i < perfect ? 4 : powerMultiplier;
            if (power > voltage / next) break;
            power *= next;
            work /= i < perfect ? 4 : timeDivisor;
        }
        return power * work;
    }
}
