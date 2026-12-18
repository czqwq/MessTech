package com.MessTech.common.machine.AIC.assembly;

import static gregtech.api.util.GTRecipeConstants.FOG_PLASMA_MULTISTEP;
import static gregtech.api.util.GTRecipeConstants.FOG_PLASMA_TIER;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.EE;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.FDIM;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.GGEBE;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.GPCI;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.SEFCP;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.START;
import static tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade.TCT;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;

import appeng.util.item.AEItemStack;
import gregtech.api.enums.Materials;
import gregtech.api.util.GTRecipe;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;
import tectech.thing.metaTileEntity.multi.godforge.MTEExoticModule;
import tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods;
import tectech.thing.metaTileEntity.multi.godforge.MTEMoltenModule;
import tectech.thing.metaTileEntity.multi.godforge.MTEPlasmaModule;
import tectech.thing.metaTileEntity.multi.godforge.MTESmeltingModule;
import tectech.thing.metaTileEntity.multi.godforge.upgrade.ForgeOfGodsUpgrade;
import tectech.thing.metaTileEntity.multi.godforge.util.ForgeOfGodsData;
import tectech.thing.metaTileEntity.multi.godforge.util.GodforgeMath;

/** BottledChaosComplexStructures and BottledChaosModuleStacking, using GT5U's own upgrade graph. */
final class AssemblyGodforge {

    private AssemblyGodforge() {}

    private record Key(MTEBaseModule module, int profile) {}

    private record Preset(MTEBaseModule module, int fuel, Set<ForgeOfGodsUpgrade> path) {}

    private static final Map<Key, Preset> PRESETS = new ConcurrentHashMap<>();

    static int rings(int profile) {
        return 1 + (profile - 1) / 3;
    }

    private static Set<ForgeOfGodsUpgrade> path(int profile) {
        return switch (profile) {
            case 1 -> maximumPath(1, EnumSet.of(TCT, GGEBE));
            case 2 -> maximumPath(1, EnumSet.of(SEFCP, GGEBE));
            case 3 -> maximumPath(1, EnumSet.of(SEFCP, TCT));
            case 4 -> maximumPath(2, EnumSet.of(SEFCP));
            case 5 -> maximumPath(2, EnumSet.of(TCT));
            case 6 -> maximumPath(2, EnumSet.of(GGEBE));
            case 7 -> maximumPath(3, EnumSet.noneOf(ForgeOfGodsUpgrade.class));
            default -> throw new IllegalArgumentException("profile");
        };
    }

    static void chargeUpgrades(AssemblyResources materials, int profile) {
        var path = path(profile);
        int shards = 0;
        for (ForgeOfGodsUpgrade upgrade : path) {
            shards = Math.addExact(shards, upgrade.getShardCost());
            if (upgrade == START && !upgrade.hasExtraCost())
                throw new IllegalArgumentException("Godforge upgrade costs have not been registered");
            for (ItemStack cost : upgrade.getExtraCostNoNulls())
                materials.add(AEItemStack.create(cost), cost.stackSize);
        }
        if (shards > 0) materials.add(AEItemStack.create(Materials.GravitonShard.getGems(1)), shards);
    }

    /** Native prerequisite/split checks select reachable upgrades without exceeding the host's ring count. */
    private static EnumSet<ForgeOfGodsUpgrade> maximumPath(int rings, Set<ForgeOfGodsUpgrade> excluded) {
        EnumSet<ForgeOfGodsUpgrade> path = EnumSet.noneOf(ForgeOfGodsUpgrade.class);
        ForgeOfGodsData data = new ForgeOfGodsData();
        boolean changed;
        do {
            changed = false;
            for (ForgeOfGodsUpgrade upgrade : ForgeOfGodsUpgrade.VALUES) {
                if (path.contains(upgrade) || excluded.contains(upgrade)
                    || upgrade == ForgeOfGodsUpgrade.CD && rings < 2
                    || upgrade == ForgeOfGodsUpgrade.END && rings < 3) continue;
                int availableBranches = 1 + (path.contains(ForgeOfGodsUpgrade.CD) ? 1 : 0)
                    + (path.contains(ForgeOfGodsUpgrade.END) ? 1 : 0);
                if (!data.getUpgrades()
                    .checkPrerequisites(upgrade)
                    || !data.getUpgrades()
                        .checkSplit(upgrade, availableBranches))
                    continue;
                data.getUpgrades()
                    .unlockUpgrade(upgrade);
                path.add(upgrade);
                changed = true;
            }
        } while (changed);
        if (!path.contains(
            rings == 3 ? ForgeOfGodsUpgrade.END : rings == 2 ? ForgeOfGodsUpgrade.CD : START))
            throw new IllegalArgumentException("Incomplete Godforge ring upgrade path");
        return path;
    }

    private static Preset calculate(Key key) {
        var prototype = key.module();
        int rings = rings(key.profile());
        var path = path(key.profile());
        MTEBaseModule module = (MTEBaseModule) prototype.newMetaEntity(null);
        ForgeOfGodsData data = new ForgeOfGodsData();
        for (ForgeOfGodsUpgrade upgrade : path) data.getUpgrades()
            .unlockUpgrade(upgrade);
        data.setRingAmount(rings);
        data.setSelectedFuelType(2);
        data.setFuelConsumptionFactor(GodforgeMath.calculateMaxFuelFactor(data));
        data.setMaxBatteryCharge(Long.MAX_VALUE);
        data.setInternalBattery(data.getMaxBatteryCharge() / 2);
        GodforgeMath.calculateMaxHeatForModules(module, data);
        GodforgeMath.calculateMaxParallelForModules(module, data);
        GodforgeMath.calculateSpeedBonusForModules(module, data);
        GodforgeMath.calculateEnergyDiscountForModules(module, data);
        GodforgeMath.setMiscModuleParameters(module, data);
        return new Preset(
            module,
            Math.toIntExact((long) Math.max(GodforgeMath.calculateFuelConsumption(data) * 5, 1)),
            path);
    }

    static AssemblyProfile bind(Configuration source, Map<Configuration, Long> installed, GTRecipe recipe, long voltage,
        int heat) {
        MTEBaseModule prototype = (MTEBaseModule) source.machine();
        ForgeOfGodsUpgrade required = prototype instanceof MTESmeltingModule ? START
            : prototype instanceof MTEMoltenModule ? FDIM
                : prototype instanceof MTEPlasmaModule ? GPCI : prototype instanceof MTEExoticModule ? EE : null;
        BigInteger total = BigInteger.ZERO;
        for (var entry : installed.entrySet()) {
            if (entry.getKey()
                .machine() instanceof MTEBaseModule
                && entry.getKey()
                    .heat() != Integer.MAX_VALUE)
                total = total.add(BigInteger.valueOf(entry.getValue()));
        }
        AssemblyProfile best = null;
        double duration = Double.POSITIVE_INFINITY;
        for (var entry : installed.entrySet()) {
            Configuration host = entry.getKey();
            if (!(host.machine() instanceof MTEForgeOfGods)) continue;
            int positions = 4 + 4 * rings(host.profile());
            BigInteger hosts = BigInteger.valueOf(entry.getValue());
            if (hosts.multiply(BigInteger.valueOf(positions))
                .compareTo(total) < 0) continue;
            Preset preset = PRESETS.computeIfAbsent(new Key(prototype, host.profile()), AssemblyGodforge::calculate);
            MTEBaseModule module = preset.module();
            if (!preset.path()
                .contains(required) || module.getHeat() < heat
                || module.getPlasmaTier() < recipe.getMetadataOrDefault(FOG_PLASMA_TIER, 0)
                || recipe.getMetadataOrDefault(FOG_PLASMA_MULTISTEP, false) && !module.isMultiStepPlasma()) continue;
            for (var combination : combinations(BigInteger.valueOf(installed.get(source)), positions, hosts)) {
                AssemblyProfile value = new AssemblyProfile();
                value.set(
                    (long) module.getCalculatedMaxParallel() * combination.parallel(),
                    module.getEnergyDiscount(),
                    module.getSpeedBonus() / combination.speedMultiplier());
                value.timeDivisor = module.getOverclockTimeFactor();
                if (module instanceof MTESmeltingModule || module instanceof MTEMoltenModule)
                    value.discount(module.getHeatForOC(), heat, module.getHeatEnergyDiscount());
                value.upkeep = new FluidStack[] { Materials.MHDCSM.getMolten(preset.fuel()) };
                value.period = 100;
                value.hosts = entry.getValue();
                value.hostProfile = host.profile();
                double cost = value.cost(recipe, voltage);
                if (cost < duration) {
                    duration = cost;
                    best = value;
                }
            }
        }
        if (best == null) throw new IllegalArgumentException("godforge");
        return best;
    }

    private static final BigInteger EIGHT = BigInteger.valueOf(8);
    private static final BigInteger THIRTY_SIX = BigInteger.valueOf(36);

    static BigInteger speed(BigInteger quantity) {
        if (quantity.signum() <= 0) return BigInteger.ZERO;
        if (quantity.compareTo(THIRTY_SIX) >= 0) return EIGHT.add(
            quantity.subtract(THIRTY_SIX)
                .divide(EIGHT));
        int speed = 1;
        int threshold = 3;
        while (quantity.intValue() >= threshold) {
            speed++;
            threshold += speed + 1;
        }
        return BigInteger.valueOf(speed);
    }

    private static BigInteger cost(BigInteger speed) {
        return speed.compareTo(EIGHT) <= 0 ? speed.multiply(speed.add(BigInteger.ONE))
            .divide(BigInteger.valueOf(2))
            : THIRTY_SIX.add(
                speed.subtract(EIGHT)
                    .multiply(EIGHT));
    }

    private record Combination(int parallel, BigInteger lowerSpeed, int faster, BigInteger unused) {

        public BigInteger throughput() {
            return lowerSpeed.multiply(BigInteger.valueOf(parallel))
                .add(BigInteger.valueOf(faster));
        }

        public double speedMultiplier() {
            return throughput().doubleValue() / parallel;
        }
    }

    /**
     * Every parallel count remains a candidate. Convex tier costs make adjacent speed tiers optimal at that count.
     * The caller compares actual recipe durations, not just parallel times speed.
     */
    private static List<Combination> combinations(BigInteger quantity, int positions, BigInteger stacks) {
        List<Combination> result = new ArrayList<>();
        if (quantity.signum() <= 0 || stacks.signum() <= 0 || positions <= 0) return result;
        int maximum = quantity.min(BigInteger.valueOf(positions))
            .intValueExact();
        BigInteger maximumSpeed = quantity.compareTo(BigInteger.valueOf(positions)) <= 0 ? BigInteger.ONE
            : speed(stacks);
        for (int parallel = 1; parallel <= maximum; parallel++) {
            BigInteger count = BigInteger.valueOf(parallel);
            BigInteger base = speed(quantity.divide(count));
            BigInteger nextCost = cost(base.add(BigInteger.ONE)).subtract(cost(base));
            BigInteger throughput = count.multiply(base)
                .add(
                    quantity.subtract(count.multiply(cost(base)))
                        .divide(nextCost))
                .min(count.multiply(maximumSpeed));
            BigInteger[] tiers = throughput.divideAndRemainder(count);
            int faster = tiers[1].intValueExact();
            BigInteger used = cost(tiers[0]).multiply(BigInteger.valueOf(parallel - faster))
                .add(cost(tiers[0].add(BigInteger.ONE)).multiply(BigInteger.valueOf(faster)));
            result.add(new Combination(parallel, tiers[0], faster, quantity.subtract(used)));
        }
        return result;
    }
}
