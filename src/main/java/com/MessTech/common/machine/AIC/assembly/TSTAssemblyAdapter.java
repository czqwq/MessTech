package com.MessTech.common.machine.AIC.assembly;

import static gregtech.api.util.GTRecipeConstants.COMPRESSION_TIER;
import static gregtech.api.util.GTRecipeConstants.GLASS;

import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;
import com.Nxer.TwistSpaceTechnology.common.GTCMItemList;
import com.Nxer.TwistSpaceTechnology.common.block.meta.casing.PhotonControllerUpgradeCasing;
import com.Nxer.TwistSpaceTechnology.common.block.meta.multiuse.BlockMultiUseCore;
import com.Nxer.TwistSpaceTechnology.common.init.TstBlocks;
import com.Nxer.TwistSpaceTechnology.common.machine.GTCM_CrystallineInfinitier;
import com.Nxer.TwistSpaceTechnology.common.machine.MiscHelper;
import com.Nxer.TwistSpaceTechnology.common.machine.TST_BallLightning;
import com.Nxer.TwistSpaceTechnology.common.machine.TST_MegaMacerator;
import com.Nxer.TwistSpaceTechnology.common.machine.ValueEnum;
import com.Nxer.TwistSpaceTechnology.common.recipeMap.GTCMRecipe;
import com.Nxer.TwistSpaceTechnology.config.Config;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import bartworks.API.recipe.BartWorksRecipeMaps;
import goodgenerator.loader.Loaders;
import gregtech.api.enums.HeatingCoilLevel;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.IHeatingCoil;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gtPlusPlus.xmod.thermalfoundation.fluid.TFFluids;
import tectech.thing.casing.TTCasingsContainer;

/** TST BottledChaosMachineParameters. All TST references stay in this lazily loaded implementation. */
final class TSTAssemblyAdapter implements AssemblyMachineAdapter {

    private static final Set<String> MACHINES = Set.of(
        "com.Nxer.TwistSpaceTechnology.common.machine.GTCM_CrystallineInfinitier",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_HolySeparator",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_IntensifyChemicalDistorter",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_MagneticDomainConstructor",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_MagneticDrivePressureFormer",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_MagneticMixer",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_MoleculeDeconstructor",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_PhysicalFormSwitcher",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_PreciseHighEnergyPhotonicQuantumMaster",
        "com.Nxer.TwistSpaceTechnology.common.machine.GT_TileEntity_SpaceScaler",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_AdvancedMegaOilCracker",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_BallLightning",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_BiosphereIII",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_CoreDeviceOfHumanPowerGenerationFacility",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_GiantVacuumDryingFurnace",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_HephaestusAtelier",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_IndistinctTentacle",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_IndustrialMagnetarSeparator",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_ManufacturingCenter",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_MiracleDoor",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_HyperThermalConvector",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_MegaDigester",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_MegaMacerator",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_Scavenger",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_SwelegfyrBlastFurnace",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_ThermalEnergyDevourer",
        "com.Nxer.TwistSpaceTechnology.common.machine.TST_VacuumFilterExtractor",
        "com.Nxer.TwistSpaceTechnology.common.modularizedMachine.MM_IndistinctTentaclePrototypeMK2",
        "com.Nxer.TwistSpaceTechnology.common.modularizedMachine.MM_DimensionallyTranscendentMatterPlasmaForgePrototypeMK2",
        "com.Nxer.TwistSpaceTechnology.common.modularizedMachine.MM_LargeNeutronOscillator");

    @Override
    public boolean supports(IMetaTileEntity machine) {
        return MACHINES.contains(
            machine.getClass()
                .getName());
    }

    @Override
    public void charge(IMetaTileEntity machine, int profile, AssemblyResources bill) {
        if (machine.getClass()
            .getSimpleName()
            .equals("TST_BallLightning") && profile != 1) throw new IllegalArgumentException("profile");
        if (machine.getClass()
            .getSimpleName()
            .equals("TST_SwelegfyrBlastFurnace")) {
            if (profile > 2) throw new IllegalArgumentException("profile");
            if (profile == 2) bill.add(AEItemStack.create(GTCMItemList.SwelegfyrUpgradeChip.get(1)), 1);
        }
    }

    // These two settings were added after the compile-only API version.
    private static Number setting(String name) {
        try {
            Object value = Config.class.getField(name)
                .get(null);
            return value instanceof Boolean flag ? (flag ? 1 : 0) : (Number) value;
        } catch (ReflectiveOperationException incompatible) {
            throw new IllegalArgumentException(name, incompatible);
        }
    }

    private static long powerOfTwo(long power) {
        return power >= 31 ? Integer.MAX_VALUE : power < 0 ? 0 : 1L << (int) power;
    }

    @Override
    public AssemblyProfile evaluate(Configuration source, RecipeMap<?> pool, GTRecipe recipe, long voltage,
        AssemblyResources inputs, int requiredHeat) {
        String machine = source.machine()
            .getClass()
            .getSimpleName();
        int t = GTUtility.getTier(voltage);
        int p = t;
        int recipeTier = GTUtility.getTier(recipe.mEUt);
        int shape = source.profile();
        int requiredGlassTier = recipe.getMetadataOrDefault(GLASS, 0);
        ItemStack requiredSpecialInput = recipe.mSpecialItems instanceof ItemStack item ? item : null;
        Upgrades u = new Upgrades(source);
        int c = u.coil.getTier();
        AssemblyProfile value = new AssemblyProfile();
        value.heat = source.heat();
        switch (machine) {
            case "GT_TileEntity_HolySeparator" -> {
                value.set(
                    (long) ValueEnum.ParallelPerPiece_HolySeparator * shape,
                    1,
                    Math.pow(ValueEnum.SpeedBonus_MultiplyPerTier_HolySeparator, p));
                if (shape >= ValueEnum.Piece_EnablePerfectOverclock_HolySeparator) value.timeDivisor = 4;
            }
            case "TST_VacuumFilterExtractor" -> {
                if (pool != RecipeMaps.distillationTowerRecipes && pool != RecipeMaps.distilleryRecipes)
                    throw new IllegalArgumentException("machine");
                value.set(Integer.MAX_VALUE, 0.5, 1d / (1 + p));
                if (pool == RecipeMaps.distilleryRecipes) value.timeDivisor = 4;
            }
            case "TST_IndustrialMagnetarSeparator" -> value.set(4L * t, 0.8, 0.25);
            case "GT_TileEntity_PhysicalFormSwitcher" -> value.set(Integer.MAX_VALUE, 1, Math.pow(0.9, p));
            case "GT_TileEntity_IntensifyChemicalDistorter" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                if (pool == RecipeMaps.chemicalPlantRecipes) {
                    if (c < HeatingCoilLevel.UMV.getTier()) throw new IllegalArgumentException("heat");
                } else if (pool != RecipeMaps.multiblockChemicalReactorRecipes)
                    throw new IllegalArgumentException("machine");
                value.set(ValueEnum.Parallel_LCRMode_IntensifyChemicalDistorter, 1, 1d / Math.max(1, c + 1));
                value.timeDivisor = 4;
            }
            case "GT_TileEntity_MagneticMixer" -> value.set(Integer.MAX_VALUE, 1, Math.pow(0.8, p));
            case "TST_Scavenger" -> value.set(Integer.MAX_VALUE, 0.6, Math.pow(0.8, p));
            case "TST_MegaDigester" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                value.set(setting("Parallel_MegaDigester").intValue(), 1, 1F / (c + 1));
                value.timeDivisor = setting("EnablePerfectOverclock_MegaDigester").intValue() != 0 ? 4 : 2;
                value.requiresHeat = true;
            }
            case "TST_BallLightning" -> {
                if (pool != RecipeMaps.arcFurnaceRecipes || shape != 1
                    || u.fusion < 1
                    || c < HeatingCoilLevel.UMV.getTier()
                    || u.ballField < 1) throw new IllegalArgumentException("machine");
                value.set(powerOfTwo((long) u.fusion * c), 1, 1);
                value.timeDivisor = u.ballField >= 3 ? 4 : 2;
                value.maximumRecipeTier = u.glass < 12 ? u.glass : -1;
            }
            case "TST_IndistinctTentacle" -> {
                if (pool != RecipeMaps.assemblerRecipes || u.component < 0)
                    throw new IllegalArgumentException("machine");
                value.set(Integer.MAX_VALUE, 1, 0.25);
                value.timeDivisor = u.component >= recipeTier ? 4 : 2;
                value.maximumRecipeTier = u.component + 2;
            }
            case "GTCM_CrystallineInfinitier" -> {
                if (pool != RecipeMaps.autoclaveRecipes && pool != RecipeMaps.chemicalBathRecipes)
                    throw new IllegalArgumentException("machine");
                if (u.field < 1 || u.glass < 1) throw new IllegalArgumentException("machine");
                value.set(
                    Math.min(Integer.MAX_VALUE, (long) u.glass * u.field * p),
                    1d / u.field,
                    pool == RecipeMaps.chemicalBathRecipes ? 0.0625 : 0.25);
                value.timeDivisor = u.field >= 3 ? 4 : 2;
            }
            case "TST_ManufacturingCenter" -> {
                if (u.core < 5) throw new IllegalArgumentException("machine");
                value.set(2L * t, 1 - 0.15 * Math.max(u.core - 5, 0), 1 / (1.2 + 0.5 * (u.core - 5)));
                value.maximumRecipeTier = u.core;
                value.compressionTier = 0;
            }
            case "TST_BiosphereIII" -> {
                if (pool == RecipeMaps.brewingRecipes || pool == RecipeMaps.fermentingRecipes)
                    value.set(powerOfTwo(Math.max(2L * u.glass - 6, 0)), 1, 0.25);
                else {
                    long dishes = requiredSpecialInput == null ? 0
                        : inputs.amount(AEItemStack.create(requiredSpecialInput));
                    if (requiredSpecialInput == null || dishes <= 0) throw new IllegalArgumentException("culture");
                    if (u.glass < requiredGlassTier) throw new IllegalArgumentException("glass");
                    value.set(dishes, 1, 1 / (1.6 + 0.6 * (u.glass - requiredGlassTier)));
                }
            }
            case "TST_AdvancedMegaOilCracker" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                value.set(256, 1d / (c + 1), 0.5);
                value.timeDivisor = u.coil == HeatingCoilLevel.UXV || u.coil == HeatingCoilLevel.MAX ? 4 : 2;
            }
            case "GT_TileEntity_MagneticDomainConstructor" -> value.set(64L * shape, 1, Math.pow(0.75, p));
            case "GT_TileEntity_SpaceScaler" -> {
                if (pool != RecipeMaps.compressorRecipes && pool != RecipeMaps.extractorRecipes
                    && pool != BartWorksRecipeMaps.electricImplosionCompressorRecipes)
                    throw new IllegalArgumentException("machine");
                int requiredField = pool == BartWorksRecipeMaps.electricImplosionCompressorRecipes ? 11 : 1;
                if (u.field < requiredField) throw new IllegalArgumentException("field");
                if (pool == RecipeMaps.compressorRecipes)
                    value.compressionTier = u.field >= 11 ? Integer.MAX_VALUE : u.field - 1;
                value.set(Integer.MAX_VALUE, 1, u.field >= 2 ? 0.1 : 1);
                value.timeDivisor = u.field >= 2 ? 4 : 2;
            }
            case "TST_CoreDeviceOfHumanPowerGenerationFacility" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                value.set(Integer.MAX_VALUE, 1, 1d / (c + 1));
                value.timeDivisor = 4;
            }
            case "GT_TileEntity_MagneticDrivePressureFormer" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                boolean extruder = pool == RecipeMaps.extruderRecipes;
                value.set(
                    Config.Parallel_MagneticDrivePressureFormer,
                    Config.EU_Multiplier_MagneticDrivePressureFormer,
                    1d / ((extruder ? Config.SpeedUpMultiplier_ExtruderMode_MagneticDrivePressureFormer
                        : Config.SpeedUpMultiplier_OtherMode_MagneticDrivePressureFormer)
                        * (1 + c * Config.SpeedUpMultiplier_Coil_MagneticDrivePressureFormer)));
                value.timeDivisor = !extruder
                    || c >= Config.CoilTier_EnablePerfectOverclockExtruderMode_MagneticDrivePressureFormer ? 4 : 2;
            }
            case "GT_TileEntity_PreciseHighEnergyPhotonicQuantumMaster" -> {
                if (pool != RecipeMaps.laserEngraverRecipes) throw new IllegalArgumentException("machine");
                value.set(256, 1, 1d / (2 * (1 + u.photonSpeed / 10000d)));
                value.timeDivisor = u.photonPerfect ? 4 : 2;
            }
            case "TST_MegaMacerator" -> {
                if (u.maceratorTier < 1) throw new IllegalArgumentException("machine");
                long parallel = u.maceratorTier >= 3 ? Integer.MAX_VALUE : u.maceratorTier == 2 ? 32768 : 128;
                value.set(parallel, 1, u.glass >= 12 || u.glass > recipeTier ? 0.125 : 1);
            }
            case "GT_TileEntity_MoleculeDeconstructor" -> {
                if (pool != RecipeMaps.centrifugeNonCellRecipes && pool != RecipeMaps.electrolyzerNonCellRecipes)
                    throw new IllegalArgumentException("machine");
                value.set(24L * shape, 1, Math.pow(0.9, p));
                value.timeDivisor = shape >= 16 ? 4 : 2;
            }
            case "TST_GiantVacuumDryingFurnace" -> {
                if (c < 0) throw new IllegalArgumentException("machine");
                value.set(Math.min(Integer.MAX_VALUE, (long) shape * (c + 1) * 32), 1, 2 * Math.pow(0.8, p) / (c + 1));
            }
            case "TST_ThermalEnergyDevourer" -> value.set(1024, 1, 1d / (2 * (1 + p)));
            case "MM_IndistinctTentaclePrototypeMK2", "MM_LargeNeutronOscillator", "MM_DimensionallyTranscendentMatterPlasmaForgePrototypeMK2" -> {
                value.set(Integer.MAX_VALUE, 1, 1);
                value.requiresHeat = machine.equals("MM_DimensionallyTranscendentMatterPlasmaForgePrototypeMK2");
                if (machine.equals("MM_IndistinctTentaclePrototypeMK2")) {
                    value.timeDivisor = 1;
                    value.powerMultiplier = 1;
                }
            }
            case "TST_MiracleDoor" -> {
                if (pool != GTCMRecipe.StellarForgeRecipeMap && pool != GTCMRecipe.StellarForgeAlloySmelterRecipeMap)
                    throw new IllegalArgumentException("machine");
                value.euMultiplier = Math.max(
                    1,
                    pool == GTCMRecipe.StellarForgeRecipeMap ? Config.multiplierOfMiracleDoorEUCostEBFMode
                        : Config.multiplierOfMiracleDoorEUCostABSMode);
                value.roundItem = java.util.Objects.requireNonNull(MiscHelper.CRITICAL_PHOTON);
                // Native Miracle Door recipes have no coil-temperature admission limit.
                value.heat = Integer.MAX_VALUE;
                value.maximumOverclocks = 0;
                value.timeDivisor = value.powerMultiplier = 1;
            }
            case "TST_HyperThermalConvector" -> {
                if (pool != GTCMRecipe.RapidCoolingDownRecipeMap) throw new IllegalArgumentException("machine");
                value.maximumOverclocks = 0;
                value.timeDivisor = value.powerMultiplier = 1;
            }
            case "TST_SwelegfyrBlastFurnace" -> {
                value.set(shape > 1 ? 256 : 4096, 1, 1d / 3.9);
                value.heat = shape > 1 ? (long) (Math.floor(Math.pow(value.heat, 1.08) / 100) * 100 + 1) : value.heat;
                value.heatDiscount = 0.9;
                value.upkeep = new FluidStack[] { new FluidStack(
                    TFFluids.fluidPyrotheum,
                    shape > 1 ? (int) Math.min(Integer.MAX_VALUE, value.heat / 5) : 1000) };
            }
            case "TST_HephaestusAtelier" -> {
                if (pool != RecipeMaps.furnaceRecipes) throw new IllegalArgumentException("machine");
                value.parallel = Integer.MAX_VALUE;
                value.timeDivisor = 4;
            }
            default -> throw new IllegalArgumentException("machine");
        }
        switch (machine) {
            case "TST_BallLightning", "GT_TileEntity_PhysicalFormSwitcher", "TST_MegaMacerator", "TST_SwelegfyrBlastFurnace", "GT_TileEntity_MoleculeDeconstructor", "GTCM_CrystallineInfinitier" -> value.maximumRecipeTier = u.glass
                < VoltageIndex.UMV ? u.glass : -1;
            default -> {}
        }
        if (value.maximumRecipeTier >= 0 && recipeTier > value.maximumRecipeTier)
            throw new IllegalArgumentException("voltage");
        if (recipe.getMetadata(COMPRESSION_TIER) != null
            && Math.max(recipe.mSpecialValue, recipe.getMetadataOrDefault(COMPRESSION_TIER, 0)) > value.compressionTier)
            throw new IllegalArgumentException("compression");
        if (value.heatDiscount > 0) {
            value.discount(value.heat, requiredHeat, value.heatDiscount);
            value.heat = source.heat() + 100L * Math.max(t - 2, 0);
        }
        if (requiredHeat > value.heat || value.requiresHeat && value.heat <= 0)
            throw new IllegalArgumentException("heat");
        return value;
    }

    private static final class Upgrades {

        HeatingCoilLevel coil = HeatingCoilLevel.None;
        int glass, field, ballField, fusion, maceratorTier;
        int core = -1, component = -1;
        long photonSpeed;
        boolean photonPerfect;

        Upgrades(Configuration source) {
            glass = source.glassTier();
            for (var part : source.materials()
                .stacks()) {
                ItemStack stack = ((IAEItemStack) part).getItemStack();
                Block block = Block.getBlockFromItem(stack.getItem());
                int meta = stack.getItemDamage();
                if (block instanceof IHeatingCoil heating) coil = heating.getCoilHeat(meta);
                if (block instanceof BlockMultiUseCore) core = meta;
                if (block == Loaders.componentAssemblylineCasing) component = meta;
                switch (source.machine()
                    .getClass()
                    .getSimpleName()) {
                    case "GTCM_CrystallineInfinitier", "GT_TileEntity_SpaceScaler" -> {
                        Integer tier = GTCM_CrystallineInfinitier.getBlockFieldGeneratorTier(block, meta);
                        if (tier != null) field = Math.max(field, tier);
                    }
                    case "TST_BallLightning" -> {
                        if (block == TTCasingsContainer.sBlockCasingsTT && (meta == 8 || meta == 9))
                            ballField = meta - 7;
                        if (block == TTCasingsContainer.StabilisationFieldGenerators && meta >= 0 && meta <= 8)
                            ballField = meta + 3;
                        Integer tier = TST_BallLightning.getcompactFusionCoilTier(block, meta);
                        if (tier != null) fusion = tier;
                    }
                    case "TST_MegaMacerator" -> {
                        Integer tier = TST_MegaMacerator.getTierOfBlock(block, meta);
                        if (tier != null) maceratorTier = Math.max(maceratorTier, tier);
                    }
                    case "GT_TileEntity_PreciseHighEnergyPhotonicQuantumMaster" -> {
                        if (block == TstBlocks.PhotonControllerUpgrade && meta >= 0
                            && meta < PhotonControllerUpgradeCasing.speedIncrement.length) {
                            photonSpeed += (long) PhotonControllerUpgradeCasing.speedIncrement[meta]
                                * part.getStackSize();
                            photonPerfect |= meta >= 11;
                        }
                    }
                    default -> {}
                }
            }
        }
    }
}
