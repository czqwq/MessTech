package com.MessTech.common.machine.AIC.assembly;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import bartworks.common.tileentities.multis.MTEBioVat;
import goodgenerator.blocks.tileEntity.MTENeutronActivator;
import goodgenerator.blocks.tileEntity.MTEPreciseAssembler;
import goodgenerator.blocks.tileEntity.base.MTELargeFusionComputer;
import goodgenerator.loader.Loaders;
import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HeatingCoilLevel;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.MetaTileEntityIDs;
import gregtech.api.enums.Mods;
import gregtech.api.enums.VoltageIndex;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.items.MetaGeneratedTool;
import gregtech.api.util.GTModHandler;
import gregtech.common.blocks.BlockCasings5;
import gregtech.common.blocks.ItemMachines;
import gregtech.common.items.IDMetaTool01;
import gregtech.common.items.MetaGeneratedTool01;
import gregtech.common.tileentities.machines.multi.MTECryogenicFreezer;
import gregtech.common.tileentities.machines.multi.MTEDistillationTower;
import gregtech.common.tileentities.machines.multi.MTEElectricBlastFurnace;
import gregtech.common.tileentities.machines.multi.MTEExothermicHearth;
import gregtech.common.tileentities.machines.multi.MTEFusionComputer;
import gregtech.common.tileentities.machines.multi.MTEIndustrialCuttingMachine;
import gregtech.common.tileentities.machines.multi.MTEIndustrialElectromagneticSeparator;
import gregtech.common.tileentities.machines.multi.MTEIndustrialLaserEngraver;
import gregtech.common.tileentities.machines.multi.MTEIndustrialMacerator;
import gregtech.common.tileentities.machines.multi.MTEMassSolidifier;
import gregtech.common.tileentities.machines.multi.MTEMultiFurnace;
import gregtech.common.tileentities.machines.multi.MTESpinmatron;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitDegasser;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitPhAdjustment;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitPlasmaHeater;
import gregtech.common.tileentities.machines.multi.purification.MTEPurificationUnitUVTreatment;
import gtPlusPlus.core.block.ModBlocks;
import gtPlusPlus.xmod.gregtech.api.enums.GregtechItemList;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.MTEIsaMill;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.advanced.MTEAdvEBF;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.chemplant.MTEChemicalPlant;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.mega.MTEMegaAlloyBlastSmelter;
import kubatech.loaders.ArcFurnaceElectrode;
import kubatech.tileentity.gregtech.multiblock.MTEIndustrialArcFurnace;
import tectech.thing.CustomItemList;
import tectech.thing.metaTileEntity.hatch.MTEHatchDynamoTunnel;

/** One captured shape. Equal sets of alternatives form one homogeneous, independently selectable group. */
final class AssemblyStructureBill {

    private final IMetaTileEntity machine;
    private final AssemblyResources fixed = new AssemblyResources();
    private final Map<List<IAEItemStack>, Integer> groups = new LinkedHashMap<>();
    private int exclusiveSlots;

    AssemblyStructureBill(IMetaTileEntity machine) {
        this.machine = machine;
        add(machine.getStackForm(1), 1);
    }

    private void add(ItemStack stack, int count) {
        if (stack == null || stack.getItem() == null) throw new IllegalArgumentException("Missing structure material");
        fixed.add(AEItemStack.create(stack), count);
    }

    void group(List<ItemStack> choices, int count) {
        if (choices.isEmpty()) throw new IllegalArgumentException("Missing structure material");
        if (choices.size() == 1) {
            add(choices.get(0), count);
            return;
        }
        List<IAEItemStack> variants = choices.stream()
            .map(AEItemStack::create)
            .map(s -> (IAEItemStack) s)
            .toList();
        for (var existing : groups.keySet()) {
            if (existing.size() == variants.size() && existing.containsAll(variants)
                && variants.containsAll(existing)) {
                groups.merge(existing, count, Math::addExact);
                return;
            }
        }
        groups.put(variants, count);
    }

    private static ItemStack casing(Casings casing) {
        return new ItemStack(casing.getBlock(), 1, casing.getBlockMeta());
    }

    /** Predicate-only positions have no block fallback. Account for them once, never as a random registered hatch. */
    boolean exclusive() {
        if (machine instanceof MTEElectricBlastFurnace) add(casing(Casings.HeatProofMachineCasing), 1);
        else if (machine instanceof MTEMultiFurnace) add(new ItemStack(GregTechAPI.sBlockCasings1, 1, 11), 1);
        else if (machine instanceof MTEMegaAlloyBlastSmelter) add(new ItemStack(ModBlocks.blockCasingsMisc, 1, 15), 1);
        else if (machine instanceof MTEExothermicHearth) add(casing(Casings.StructuralCokeOvenCasing), 1);
        else if (machine instanceof MTEIndustrialElectromagneticSeparator) add(ItemList.Hatch_Electromagnet.get(1), 1);
        else if (machine instanceof MTEPurificationUnitUVTreatment) add(ItemList.Hatch_LensHousing.get(1), 1);
        else if (machine instanceof MTEPurificationUnitPhAdjustment)
            add(new ItemStack(GregTechAPI.sBlockCasings9, 1, 8), 1);
        else if (machine instanceof MTEPurificationUnitPlasmaHeater)
            add(new ItemStack(GregTechAPI.sBlockCasings9, 1, exclusiveSlots == 0 ? 5 : 11), 1);
        else if (!(machine instanceof MTEIndustrialLaserEngraver)) return false;
        exclusiveSlots++;
        return true;
    }

    static boolean bioVat(IMetaTileEntity machine) {
        return machine instanceof MTEBioVat || machine.getClass()
            .getName()
            .equals("com.Nxer.TwistSpaceTechnology.common.machine.TST_BiosphereIII");
    }

    static long ignitionCapacity(IMetaTileEntity machine) {
        if (machine instanceof MTEFusionComputer fusion) return fusion.capableStartupCanonical();
        if (machine instanceof MTELargeFusionComputer fusion) return fusion.capableStartupCanonical();
        return 0;
    }

    private void options(ItemList... entries) {
        List<ItemStack> choices = new ArrayList<>();
        for (ItemList item : entries) if (item.hasBeenSet()) choices.add(item.get(1));
        group(choices, 1);
    }

    void plant() {
        add(new ItemStack(GregTechAPI.sBlockCasings9, 1, 3), 56);
        add(new ItemStack(GregTechAPI.sBlockCasings9, 1, 4), 74);
        add(new ItemStack(GregTechAPI.sBlockCasings9, 1, 5), 77);
        add(
            gregtech.api.util.GTOreDictUnificator.get(gregtech.api.enums.OrePrefixes.frameGt, Materials.Tungsten, 1),
            30);
        List<ItemStack> glass = new ArrayList<>();
        for (int color = 0; color < 16; color++) glass.add(new ItemStack(GregTechAPI.sBlockTintedGlass, 1, color));
        group(glass, 6);
    }

    void largeChemicalReactor(int profile) {
        int maximumProfile = HeatingCoilLevel.getMaxTier() + 1;
        if (profile < 1 || profile > maximumProfile) throw new IllegalArgumentException("LCR coil tier");
        HeatingCoilLevel coil = HeatingCoilLevel.getFromTier((byte) (profile - 1));
        add(new ItemStack(GregTechAPI.sBlockCasings8, 1, 0), 24);
        add(new ItemStack(GregTechAPI.sBlockCasings8, 1, 1), 1);
        add(new ItemStack(GregTechAPI.sBlockCasings5, 1, BlockCasings5.getMetaFromCoilHeat(coil)), 1);
    }

    void finish(int profile) {
        var adapter = AssemblyMachineAdapter.find(machine);
        if (adapter != null) {
            try {
                adapter.charge(machine, profile, fixed);
            } catch (LinkageError incompatible) {
                throw new IllegalArgumentException("TST", incompatible);
            }
        }
        if (machine instanceof tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods)
            AssemblyGodforge.chargeUpgrades(fixed, profile);
        if (machine instanceof MTEIndustrialCuttingMachine)
            options(ItemList.T1Sawblade, ItemList.T2Sawblade, ItemList.T3Sawblade, ItemList.T4Sawblade);
        if (machine instanceof MTEIndustrialElectromagneticSeparator) {
            if (exclusiveSlots != 1) throw new IllegalArgumentException("Magnet housing");
            options(
                ItemList.Electromagnet_Iron,
                ItemList.Electromagnet_Steel,
                ItemList.Electromagnet_Neodymium,
                ItemList.Electromagnet_Samarium,
                ItemList.Electromagnet_Tengam);
        }
        if (machine instanceof MTEIndustrialLaserEngraver) {
            if (exclusiveSlots != 1) throw new IllegalArgumentException("Laser source");
            List<ItemStack> sources = new ArrayList<>();
            for (CustomItemList source : List.of(
                CustomItemList.eM_dynamoTunnel1_IV,
                CustomItemList.eM_dynamoTunnel2_LuV,
                CustomItemList.eM_dynamoTunnel3_ZPM,
                CustomItemList.eM_dynamoTunnel4_UV,
                CustomItemList.eM_dynamoTunnel5_UHV,
                CustomItemList.eM_dynamoTunnel6_UEV,
                CustomItemList.eM_dynamoTunnel7_UIV,
                CustomItemList.eM_dynamoTunnel8_UMV,
                CustomItemList.eM_dynamoTunnel9001)) if (source.hasBeenSet()) sources.add(source.get(1));
            group(sources, 1);
        }
        if (machine instanceof MTEIndustrialMacerator && profile >= 2)
            add(GregtechItemList.Maceration_Upgrade_Chip.get(1), 1);
        if (machine instanceof MTESpinmatron) {
            List<ItemStack> rotors = new ArrayList<>(
                List.of(
                    MetaGeneratedTool01.INSTANCE
                        .getToolWithStats(IDMetaTool01.TURBINE_HUGE.ID, 1, Materials.Steel, Materials.Steel, null),
                    MetaGeneratedTool01.INSTANCE
                        .getToolWithStats(IDMetaTool01.TURBINE_LARGE.ID, 1, Materials.Steel, Materials.Steel, null),
                    MetaGeneratedTool01.INSTANCE
                        .getToolWithStats(IDMetaTool01.TURBINE.ID, 1, Materials.Steel, Materials.Steel, null),
                    MetaGeneratedTool01.INSTANCE
                        .getToolWithStats(IDMetaTool01.TURBINE_SMALL.ID, 1, Materials.Steel, Materials.Steel, null)));
            rotors.removeIf(stack -> {
                if (stack == null || !(stack.getItem() instanceof MetaGeneratedTool01 tool)) return true;
                var stats = tool.getToolStats(stack);
                Materials primary = MetaGeneratedTool.getPrimaryMaterial(stack);
                return stats == null || stats.getSpeedMultiplier() <= 0 || primary == null || primary.mToolSpeed <= 0;
            });
            group(rotors, Math.multiplyExact(profile, 2));
        }
        if (machine instanceof MTEIndustrialArcFurnace) {
            List<ItemStack> electrodes = new ArrayList<>();
            for (ArcFurnaceElectrode electrode : ArcFurnaceElectrode.values())
                electrodes.add(electrode.getElectrodeItem(1));
            group(electrodes, 1);
        }
        // The top hint's central position also accepts air, so the native air check skips it.
        if (machine instanceof MTEDistillationTower) add(new ItemStack(GregTechAPI.sBlockCasings4, 1, 1), 1);
    }

    List<Integer> sizes() {
        return groups.keySet()
            .stream()
            .map(List::size)
            .toList();
    }

    List<ItemStack> selectedItems(List<Integer> selection) {
        List<ItemStack> items = new ArrayList<>();
        for (var variants : groups.keySet()) items.add(
            variants.get(selection.get(items.size()))
                .getItemStack());
        return List.copyOf(items);
    }

    AssemblyResources select(List<Integer> selection) {
        AssemblyResources result = fixed.copy();
        int index = 0;
        for (var group : groups.entrySet()) {
            result.add(
                group.getKey()
                    .get(selection.get(index++)),
                group.getValue());
        }
        if (machine instanceof tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule) {
            // Inward-facing modules share the attachment and winding blocks with their host.
            var casings = tectech.thing.casing.TTCasingsContainer.GodforgeCasings;
            result.add(AEItemStack.create(new ItemStack(casings, 1, 0)), -17);
            result.add(AEItemStack.create(new ItemStack(casings, 1, 3)), -21);
        }
        // Dedicated components take the place of the chosen casing, including tiered chemical plant shells.
        if (machine instanceof MTEFusionComputer fusion) replace(
            result,
            fusion.getCasing(),
            fusion.getCasingMeta(),
            ItemList.HATCHES_ENERGY[fusion.tier()].get(1),
            16);
        else if (machine instanceof MTELargeFusionComputer fusion) replace(
            result,
            fusion.getCasingBlock(),
            fusion.getCasingMeta(),
            ItemList.HATCHES_ENERGY[fusion.tier()].get(1),
            32);
        else if (bioVat(machine)) {
            replace(
                result,
                GregTechAPI.sBlockCasings4,
                1,
                GregTechAPI.METATILEENTITIES[MetaTileEntityIDs.RadioHatch_HV.ID].getStackForm(1),
                1);
            ItemStack source = GTModHandler
                .getModItem(Mods.UniversalSingularities.ID, "universal.general.singularity", 1L, 26);
            if (source == null) throw new IllegalArgumentException("Naquadria singularity");
            result.add(AEItemStack.create(source), 1);
        } else if (machine instanceof MTEIsaMill)
            replace(result, ModBlocks.blockCasings5Misc, 0, GregtechItemList.Bus_Milling_Balls.get(1), 1);
        else if (machine instanceof MTECryogenicFreezer) {
            Casings shell = Casings.AdvancedCryogenicCasing;
            replace(result, shell.getBlock(), shell.getBlockMeta(), GregtechItemList.Hatch_Input_Cryotheum.get(1), 1);
        } else if (machine instanceof MTEAdvEBF)
            replace(result, ModBlocks.blockCasings3Misc, 11, GregtechItemList.Hatch_Input_Pyrotheum.get(1), 1);
        else if (machine instanceof MTEQuantumForceTransformer)
            replace(result, ModBlocks.blockCasings2Misc, 12, ItemList.Hatch_Catalyst_Bulk.get(1), 1);
        else if (machine instanceof MTEChemicalPlant) {
            for (var entry : result.stacks()) {
                ItemStack stack = ((IAEItemStack) entry).getItemStack();
                Block block = Block.getBlockFromItem(stack.getItem());
                int meta = stack.getItemDamage();
                if (block == ModBlocks.blockCustomMachineCasings && meta <= 3
                    || block == GregTechAPI.sBlockCasings2 && meta == 0
                    || block == GregTechAPI.sBlockCasings4 && meta <= 2) {
                    replace(result, block, meta, GregtechItemList.Bus_Catalysts.get(1), 1);
                    return result;
                }
            }
            throw new IllegalArgumentException("Chemical casing");
        } else if (machine instanceof MTEMassSolidifier)
            replace(result, GregTechAPI.sBlockCasings10, 13, GregtechItemList.Hatch_Solidifier_IV.get(1), 1);
        else if (machine instanceof MTENeutronActivator) {
            replace(result, GregTechAPI.sBlockCasings4, 1, Loaders.NeutronAccelerators[VoltageIndex.UMV], 1);
            replace(result, GregTechAPI.sBlockCasings4, 1, Loaders.NS, 1);
        } else if (machine instanceof MTEPurificationUnitDegasser)
            replace(result, GregTechAPI.sBlockCasings9, 11, ItemList.Hatch_DegasifierControl.get(1), 1);
        else if (machine instanceof MTEPurificationUnitUVTreatment)
            replace(result, GregTechAPI.sBlockCasings9, 12, ItemList.Hatch_LensIndicator.get(1), 1);
        else if (machine instanceof MTEPurificationUnitPhAdjustment)
            replace(result, GregTechAPI.sBlockCasings9, 7, ItemList.Hatch_pHSensor.get(1), 1);
        return result;
    }

    private static void replace(AssemblyResources bill, Block shell, int meta, ItemStack hatch, int count) {
        if (hatch == null || hatch.getItem() == null) throw new IllegalArgumentException("Missing hatch");
        bill.add(AEItemStack.create(new ItemStack(shell, 1, meta)), -count);
        bill.add(AEItemStack.create(hatch), count);
    }

    long voltage(AssemblyResources bill, int glass) {
        if (machine instanceof MTEFusionComputer fusion) return GTValues.V[fusion.tier()];
        if (machine instanceof MTELargeFusionComputer fusion) return GTValues.V[fusion.tier()];
        if (machine instanceof MTEPreciseAssembler) {
            // MTEPreciseAssembler.getMachineVoltageLimit uses the M positions in both modes.
            // UHV removes the casing cap; the assembly controller still enforces the available voltage.
            for (var entry : bill.stacks()) {
                ItemStack stack = ((IAEItemStack) entry).getItemStack();
                int tier = stack.getItemDamage();
                if (Block.getBlockFromItem(stack.getItem()) == GregTechAPI.sBlockCasings1 && tier >= 0
                    && tier <= VoltageIndex.UHV) return tier == VoltageIndex.UHV ? Long.MAX_VALUE : GTValues.V[tier];
            }
            throw new IllegalArgumentException("Precision assembler machine casing");
        }
        if (machine instanceof MTEIndustrialCuttingMachine) {
            if (bill.amount(AEItemStack.create(ItemList.T1Sawblade.get(1))) > 0) return GTValues.V[VoltageIndex.LuV];
            if (bill.amount(AEItemStack.create(ItemList.T2Sawblade.get(1))) > 0) return GTValues.V[VoltageIndex.UV];
            if (bill.amount(AEItemStack.create(ItemList.T3Sawblade.get(1))) > 0) return GTValues.V[VoltageIndex.UEV];
        }
        if (machine instanceof MTEIndustrialLaserEngraver) {
            for (var entry : bill.stacks()) {
                ItemStack stack = ((IAEItemStack) entry).getItemStack();
                if (ItemMachines.getMetaTileEntity(stack) instanceof MTEHatchDynamoTunnel laser) {
                    int tier = (int) laser.getOutputTier();
                    if (glass < tier) throw new IllegalArgumentException("Laser glass");
                    return tier < VoltageIndex.UXV ? GTValues.V[tier + 1] : Long.MAX_VALUE;
                }
            }
            throw new IllegalArgumentException("Laser source");
        }
        return Long.MAX_VALUE;
    }
}
