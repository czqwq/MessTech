package com.MessTech.common.machine.loaders;

import static com.MessTech.common.items.MTItemList.MTChaosEvolutionChamber;
import static com.MessTech.common.items.MTItemList.MTFTLCultivationCenter;
import static com.MessTech.common.items.MTItemList.MTLargeCircuitAssemblyChamber;
import static net.minecraft.util.StatCollector.translateToLocal;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import com.MessTech.common.block.AdvAssMatrixBlock;
import com.MessTech.common.block.AssMatrixBlock;
import com.MessTech.common.items.MTItemList;
import com.MessTech.common.items.MTItems;
import com.MessTech.common.machine.AIC.MTAIC;
import com.MessTech.common.machine.AIC.MTAICAssemblyModule;
import com.MessTech.common.machine.AIC.MTAICContinuousChemicalModule;
import com.MessTech.common.machine.AIC.MTAICExoticModule;
import com.MessTech.common.machine.AIC.MTAICParticleCaptureModule;
import com.MessTech.common.machine.AIC.MTAICPhaseSeparationModule;
import com.MessTech.common.machine.AIC.MTAICPlasmaModule;
import com.MessTech.common.machine.AIC.MTAICPrecisionFormingModule;
import com.MessTech.common.machine.Base.IMTModule;
import com.MessTech.common.machine.BosesCraftingArray;
import com.MessTech.common.machine.MTAssFactory;
import com.MessTech.common.machine.MTBabyAssembler;
import com.MessTech.common.machine.MTChemicalTwister;
import com.MessTech.common.machine.MTChemicalTwisterLegacy;
import com.MessTech.common.machine.MTComprehensiveMiningPlant;
import com.MessTech.common.machine.MTComputingCenter;
import com.MessTech.common.machine.MTDBBFurnace;
import com.MessTech.common.machine.MTDTPF;
import com.MessTech.common.machine.MTHugeChemicalReactor;
import com.MessTech.common.machine.MTLargeEssentiaGenerator;
import com.MessTech.common.machine.MTLargeProcessingFactory;
import com.MessTech.common.machine.MTNQDAFReactor;
import com.MessTech.common.machine.MTNanoScaleFoundry;
import com.MessTech.common.machine.MTOmegaHadronCollider;
import com.MessTech.common.machine.MTProtocolCore;
import com.MessTech.common.machine.MTReactor;
import com.MessTech.common.machine.MTReactorLegacy;
import com.MessTech.common.machine.MTSmallEssentiaSmeltery;
import com.MessTech.common.machine.MTSmallMolecularArcaneAssembler;
import com.MessTech.common.machine.MTSpaceElevator;
import com.MessTech.common.machine.hatch.MTAssemblyUplinkHatch;
import com.MessTech.common.machine.hatch.MTEHatchPatternAccess;
import com.MessTech.common.machine.hatch.MTHatchRack;
import com.MessTech.common.machine.hatch.MTInventoryInputBusME;
import com.MessTech.common.machine.hatch.MTInventoryInputHatchME;
import com.MessTech.common.machine.hatch.MTMachinePatternInput;
import com.MessTech.common.machine.hatch.MTModuleEuHatch;
import com.MessTech.common.machine.hatch.MTModuleParallelHatch;
import com.MessTech.common.machine.hatch.MTModuleSpeedHatch;
import com.MessTech.common.machine.hatch.MTPatternIntegrationCore;
import com.MessTech.common.machine.hatch.MTProcessingModuleHatch;
import com.MessTech.common.machine.hatch.MTReactorAccessHatch;
import com.MessTech.common.machine.hatch.MTReactorCoolantInputHatch;
import com.MessTech.common.machine.hatch.MTReactorHeatHatch;
import com.MessTech.common.machine.hatch.MTReactorHotCoolantOutputHatch;
import com.MessTech.common.machine.hatch.MTResearchHolder;
import com.MessTech.common.machine.hatch.MTWirelessBeamlineAdvancedOutput;
import com.MessTech.common.machine.hatch.MTWirelessBeamlineInput;
import com.MessTech.common.machine.hatch.MTWirelessBeamlineOutput;
import com.MessTech.common.machine.hatch.MTWirelessVacuumConveyorInput;
import com.MessTech.common.machine.hatch.MTWirelessVacuumConveyorOutput;
import com.MessTech.common.machine.mega.MTChaosEvolutionChamber;
import com.MessTech.common.machine.mega.MTFTLCultivationCenter;
import com.MessTech.common.machine.mega.MTLargeCircuitAssemblyChamber;
import com.MessTech.common.machine.module.SpaceModuleApiary;
import com.MessTech.common.machine.module.SpaceModuleAssemblerInfinity;
import com.MessTech.common.machine.module.SpaceModuleMinerInfinity;
import com.MessTech.common.machine.module.SpaceModulePumpInfinity;
import com.MessTech.common.machine.steam.MTSteamRegistration;
import com.MessTech.common.machine.tardis.MTTardisBox;
import com.MessTech.common.recipe.MTArcaneAssemblyRecipes;
import com.MessTech.common.recipe.MTRecipeMaps;
import com.MessTech.common.util.AuthorDynamic;
import com.MessTech.common.util.MTAnimatedTooltipHandler;
import com.MessTech.init.Config;

import appeng.api.AEApi;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Mods;
import tectech.thing.metaTileEntity.hatch.MTEHatchRack;

public class MTMachineLoader {

    public static void loadMachines() {
        final int MT_ID = 32400;
        MTItemList.MTPatternIntegrationCore.set(
            new MTPatternIntegrationCore(
                MT_ID + 93,
                "MTPatternIntegrationCore",
                translateToLocal(MTPatternIntegrationCore.NAME_KEY)).getStackForm(1));
        var terminals = AEApi.instance()
            .registries()
            .interfaceTerminal();
        terminals.register(MTPatternIntegrationCore.class);
        // Grid.getMachines indexes the concrete class, even when GT registered its parent.
        terminals.register(MTMachinePatternInput.class);
        MTItemList.MTMachinePatternInputAssembly.set(
            new MTMachinePatternInput(
                MT_ID + 94,
                "MTMachinePatternInputAssembly",
                translateToLocal("machine.pattern.input.assembly.name"),
                true).getStackForm(1));
        MTItemList.MTMachinePatternInputBus.set(
            new MTMachinePatternInput(
                MT_ID + 95,
                "MTMachinePatternInputBus",
                translateToLocal("machine.pattern.input.bus.name"),
                false).getStackForm(1));
        // Create the arcane assembly recipe map (and its NEI recipe category) here, in postInit: the category captures
        // the owning mod when it is constructed, and its recipes are only converted later at load complete.
        MTArcaneAssemblyRecipes.init();
        MTItemList.MTDTPF.set(
            new MTDTPF(
                MT_ID,
                "Dimensionally Transcendent Plasma Fusion Computer",
                translateToLocal("machine.dtpf.name")).getStackForm(1L));
        // 注册实时动画作者行(gtnhlib AnimatedTooltipHandler 渲染时逐帧求值,同 GT5U LoaderMetaTileEntities)
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTDTPF.get(1));

        MTEHatchRack.run();
        // Rack components go into our own Computing Center NEI list, independent of GT5U's QC list.
        MTRecipeMaps.populateComputingCenterFakeRecipes();
        MTRecipeMaps.populateAssFactoryAssemblyLineRecipes();

        MTItemList.MTComputingCenter.set(
            new MTComputingCenter(MT_ID + 1, "Nano Computing Center", translateToLocal("machine.computingcenter.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTComputingCenter.get(1));
        MTItemList.MTHatchRack.set(
            new MTHatchRack(MT_ID + 2, "Computing Rack", translateToLocal("machine.computingcenter.hatchrack"), 8)
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTHatchRack.get(1));
        MTItemList.MTResearchHolder.set(
            new MTResearchHolder(MT_ID + 96, "MTResearchHolder", translateToLocal("machine.researchholder.name"), 8)
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTResearchHolder.get(1));

        MTItemList.MTAssFactory.set(
            new MTAssFactory(MT_ID + 3, "Assembly Factory", translateToLocal("machine.assfactory.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAssFactory.get(1));

        MTItemList.AssMatrixBlock.set(AssMatrixBlock.getItemStack());
        MTItemList.AdvAssMatrixBlock.set(AdvAssMatrixBlock.getItemStack());

        MTItemList.SpaceModulePumpInfinity.set(
            new SpaceModulePumpInfinity(
                MT_ID + 4,
                "Space Module Pump Infinity",
                translateToLocal("machine.spacemodulepump.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModulePumpInfinity.get(1));
        MTItemList.SpaceModuleMinerInfinity.set(
            new SpaceModuleMinerInfinity(
                MT_ID + 5,
                "Space Module Miner Infinity",
                translateToLocal("machine.spacemoduleminer.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleMinerInfinity.get(1));
        MTItemList.SpaceModuleAssemblerInfinity.set(
            new SpaceModuleAssemblerInfinity(
                MT_ID + 14,
                "Space Module Assembler Infinity",
                translateToLocal("machine.spacemoduleassembler.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleAssemblerInfinity.get(1));
        // Space apiary modules: four tiers, one class each (see SpaceModuleApiary), on tiers 10/12/14/15
        // (UEV/UIV/MAX/top) - GTValues.V has only 16 entries, so TST's tiers 18 and 25 cannot be used here.
        MTItemList.SpaceModuleApiaryMK1.set(
            new SpaceModuleApiary.MK1(
                MT_ID + 73,
                "Space Module Apiary MK-I",
                translateToLocal("machine.spacemoduleapiary1.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleApiaryMK1.get(1));
        MTItemList.SpaceModuleApiaryMK2.set(
            new SpaceModuleApiary.MK2(
                MT_ID + 74,
                "Space Module Apiary MK-II",
                translateToLocal("machine.spacemoduleapiary2.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleApiaryMK2.get(1));
        MTItemList.SpaceModuleApiaryMK3.set(
            new SpaceModuleApiary.MK3(
                MT_ID + 75,
                "Space Module Apiary MK-III",
                translateToLocal("machine.spacemoduleapiary3.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleApiaryMK3.get(1));
        MTItemList.SpaceModuleApiaryMK4.set(
            new SpaceModuleApiary.MK4(
                MT_ID + 76,
                "Space Module Apiary MK-IV",
                translateToLocal("machine.spacemoduleapiary4.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.SpaceModuleApiaryMK4.get(1));

        // Our own Space Elevator: the GT5U elevator logic on a single 95 x 122 x 78 structure with 64 module bays.
        // MT_ID + 38 is the first free slot after the reactor / coolant / space module ID groups.
        MTItemList.MTSpaceElevator.set(
            new MTSpaceElevator(MT_ID + 38, "MTSpaceElevator", translateToLocal("machine.mtspaceelevator.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTSpaceElevator.get(1));

        MTItemList.MTNQDAFReactor.set(
            new MTNQDAFReactor(
                MT_ID + 6,
                "Large Naquadah Annihilation Field Reactor",
                translateToLocal("machine.nqdafreactor.name")).getStackForm(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTNQDAFReactor.get(1));

        MTItemList.MTInventoryInputBusME.set(
            new MTInventoryInputBusME(
                MT_ID + 7,
                "Inventory Input Bus (ME)",
                translateToLocal("machine.meinventory.inputbus.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTInventoryInputBusME.get(1));
        MTItemList.MTInventoryInputHatchME.set(
            new MTInventoryInputHatchME(
                MT_ID + 8,
                "Inventory Input Hatch (ME)",
                translateToLocal("machine.meinventory.inputhatch.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTInventoryInputHatchME.get(1));

        MTItemList.MTWirelessVacuumConveyorInput.set(
            new MTWirelessVacuumConveyorInput(
                MT_ID + 9,
                "Wireless Vacuum Conveyor Input",
                translateToLocal("machine.wirelessvacuum.input.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTWirelessVacuumConveyorInput.get(1));
        MTItemList.MTWirelessVacuumConveyorOutput.set(
            new MTWirelessVacuumConveyorOutput(
                MT_ID + 10,
                "Wireless Vacuum Conveyor Output",
                translateToLocal("machine.wirelessvacuum.output.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTWirelessVacuumConveyorOutput.get(1));

        // Wireless particle beam hatches: data-stick address pairing, the same flow as the wireless vacuum conveyor
        // but with no colour rule, strictly 1:1 and no beamline pipes; the filtered variant keeps GT5U's particle
        // blacklist GUI.
        MTItemList.MTWirelessBeamlineInput.set(
            new MTWirelessBeamlineInput(
                MT_ID + 70,
                "MTWirelessBeamlineInput",
                translateToLocal("machine.wirelessbeamline.input.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTWirelessBeamlineInput.get(1));
        MTItemList.MTWirelessBeamlineOutput.set(
            new MTWirelessBeamlineOutput(
                MT_ID + 71,
                "MTWirelessBeamlineOutput",
                translateToLocal("machine.wirelessbeamline.output.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTWirelessBeamlineOutput.get(1));
        MTItemList.MTWirelessBeamlineAdvancedOutput.set(
            new MTWirelessBeamlineAdvancedOutput(
                MT_ID + 72,
                "MTWirelessBeamlineAdvancedOutput",
                translateToLocal("machine.wirelessbeamline.advanced.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTWirelessBeamlineAdvancedOutput.get(1));

        MTItemList.MTOmegaHadronCollider.set(
            new MTOmegaHadronCollider(MT_ID + 98, "MTOmegaHadronCollider", translateToLocal("machine.omega.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTOmegaHadronCollider.get(1));
        MTAnimatedTooltipHandler.addItemTooltip(
            MTItemList.MTOmegaAutoReturnUpgrade.get(1),
            () -> translateToLocal("item.messtech.omegaAutoReturnUpgrade.tooltip"));

        MTItemList.MTNanoScaleFoundry.set(
            new MTNanoScaleFoundry(MT_ID + 11, "Nano-Scale Foundry", translateToLocal("machine.nanoscale.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTNanoScaleFoundry.get(1));

        MTItemList.MTDBBFurnace.set(
            new MTDBBFurnace(MT_ID + 12, "Dimensionally Brick Furnace", translateToLocal("machine.dbbfurnace.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTDBBFurnace.get(1));

        MTItemList.BosesCraftingArray.set(
            new BosesCraftingArray(
                MT_ID + 13,
                "Boses Crafting Array",
                translateToLocal("machine.bosescraftingarray.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.BosesCraftingArray.get(1));

        // Preserve the old ID and internal name for both placed machines and inventory stacks.
        MTItemList.MTReactorLegacy.set(
            new MTReactorLegacy(MT_ID + 15, "MTReactor", translateToLocal("gt.blockmachines.mtreactor.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTReactorLegacy.get(1));

        MTItemList.MTReactor.set(
            new MTReactor(MT_ID + 99, "MTVerticalReactor", translateToLocal("machine.mtreactor.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTReactor.get(1));

        // GT++/GoodGenerator ports: the Large Processing Factory and the Large Essentia Generator.
        MTItemList.MTLargeProcessingFactory.set(
            new MTLargeProcessingFactory(MT_ID + 36, "Large Processing Factory", translateToLocal("machine.lpf.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTLargeProcessingFactory.get(1));

        MTItemList.MTLargeEssentiaGenerator.set(
            new MTLargeEssentiaGenerator(MT_ID + 37, "LargeEssentiaGenerator", translateToLocal("machine.leg.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTLargeEssentiaGenerator.get(1));

        MTItemList.MTSmallEssentiaSmeltery.set(
            new MTSmallEssentiaSmeltery(
                MT_ID + 78,
                "Small Essentia Smeltery",
                translateToLocal("machine.smallessentiasmeltery.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTSmallEssentiaSmeltery.get(1));

        MTItemList.MTSmallMolecularArcaneAssembler.set(
            new MTSmallMolecularArcaneAssembler(
                MT_ID + 81,
                "Small Molecular Arcane Assembler",
                translateToLocal("machine.smallmoleculararcaneassembler.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTSmallMolecularArcaneAssembler.get(1));

        MTItemList.MTPatternAccessHatch.set(
            new MTEHatchPatternAccess(
                MT_ID + 82,
                "Pattern Access Hatch",
                translateToLocal("machine.patternaccesshatch.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTPatternAccessHatch.get(1));

        // Reactor access hatches: one variant per tier, EV (1 page) through UIV (8 pages).
        for (int i = 0; i < MTItemList.REACTOR_ACCESS_HATCHES.length; i++) {
            int tier = MTReactorAccessHatch.MIN_TIER + i;
            String tierName = GTValues.VN[tier];
            MTItemList item = MTItemList.REACTOR_ACCESS_HATCHES[i];
            item.set(
                new MTReactorAccessHatch(
                    MT_ID + 16 + i,
                    "MTReactorAccessHatch_" + tierName,
                    translateToLocal("machine.mtreactor.accesshatch.name") + " (" + tierName + ")",
                    tier).getStackForm(1L));
            AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), item.get(1));
        }

        // Reactor heat control hatches: one variant per tier, setting the reactor heat ceiling (EV 10k ... UIV 50M).
        for (int i = 0; i < MTItemList.REACTOR_HEAT_HATCHES.length; i++) {
            int tier = MTReactorHeatHatch.MIN_TIER + i;
            String tierName = GTValues.VN[tier];
            MTItemList item = MTItemList.REACTOR_HEAT_HATCHES[i];
            item.set(
                new MTReactorHeatHatch(
                    MT_ID + 24 + i,
                    "MTReactorHeatHatch_" + tierName,
                    translateToLocal("machine.mtreactor.heathatch.name") + " (" + tierName + ")",
                    tier).getStackForm(1L));
            AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), item.get(1));
        }

        // Reactor coolant pair for the fluid ("wet") mode: one variant each at EV by design (plumbing, not a tier gate;
        // the hatch classes have the 128,000 mB tank and the 1 mB : 1 HU ratio), so no tier loop. IDs from free slots:
        // MT_ID + 32 after the heat hatches, MT_ID + 35 because MT_ID + 33 is the legacy Twister and MT_ID + 34 is
        // MTHugeChemicalReactor.
        MTItemList.MTReactorCoolantInputHatch.set(
            new MTReactorCoolantInputHatch(
                MT_ID + 32,
                "MTReactorCoolantInputHatch",
                translateToLocal("machine.mtreactor.coolantinput.name"),
                MTReactorCoolantInputHatch.TIER).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTReactorCoolantInputHatch.get(1));
        MTItemList.MTReactorHotCoolantOutputHatch.set(
            new MTReactorHotCoolantOutputHatch(
                MT_ID + 35,
                "MTReactorHotCoolantOutputHatch",
                translateToLocal("machine.mtreactor.coolantoutput.name"),
                MTReactorHotCoolantOutputHatch.TIER).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTReactorHotCoolantOutputHatch.get(1));

        // Keep the original ID and internal name for placed controllers and items in existing worlds.
        MTItemList.MTChemicalTwisterLegacy.set(
            new MTChemicalTwisterLegacy(
                MT_ID + 33,
                "Large Chemical Twister",
                translateToLocal("gt.blockmachines.large_chemical_twister.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTChemicalTwisterLegacy.get(1));

        MTItemList.MTChemicalTwister.set(
            new MTChemicalTwister(
                MT_ID + 97,
                "MTChemicalTwister",
                translateToLocal("machine.largechemicaltwister.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTChemicalTwister.get(1));

        MTItemList.MTHugeChemicalReactor.set(
            new MTHugeChemicalReactor(
                MT_ID + 34,
                "MTHugeChemicalReactor",
                translateToLocal("machine.hugechemicalreactor.name")).getStackForm(1L));
        // Its brand line is the modular look instead of an author name, see MTModuleProjectText.
        brandAsModuleProject(MTItemList.MTHugeChemicalReactor);

        // The Comprehensive Mining Plant, ported from Elinar's standalone verification mod: an 11x10x10 mining tower
        // (front-face controller at 5,7,4) that is a wireless-powered void miner + oil extractor, output through the
        // output buses/hatches of its F region. ID + 79 because the block after + 78 (Small Essentia Smeltery) is the
        // first one free again; see the loader's other IDs.
        MTItemList.MTComprehensiveMiningPlant.set(
            new MTComprehensiveMiningPlant(
                MT_ID + 79,
                "MTComprehensiveMiningPlant",
                translateToLocal("machine.comprehensiveminingplant.name")).getStackForm(1L));
        // Hardcoded author line: "添加者: " + Elinar's petalfall-styled name, and no "Add by: MessTech" line.
        AuthorDynamic.registerElinarAuthor(MTItemList.MTComprehensiveMiningPlant.get(1));

        // 协议核心 (Protocol Core): the 16 x 52 x 16 beacon-tower that turns the placer's wireless EU into wired power
        // for the team. No author line and no recipes; MT_ID + 80 is the first free slot after the comprehensive
        // mining plant's +79.
        MTItemList.MTProtocolCore.set(
            new MTProtocolCore(MT_ID + 80, "MTProtocolCore", translateToLocal("machine.protocolcore.name"))
                .getStackForm(1L));

        // 集成工业系统「帝江号」(OMV Dijiang)，保留原注册名 AIC 和机器 ID。
        MTItemList.MTAIC.set(new MTAIC(MT_ID + 77, "AIC", translateToLocal("machine.aic.name")).getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAIC.get(1));

        // AIC 模块机器：神锻模块结构，放在 AIC 的 16 个模块槽里，由控制器连接。
        MTItemList.MTAICPlasmaModule.set(
            new MTAICPlasmaModule(MT_ID + 83, "AICPlasmaModule", translateToLocal("machine.aic.plasmamodule.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICPlasmaModule.get(1));
        MTItemList.MTAICExoticModule.set(
            new MTAICExoticModule(MT_ID + 84, "AICExoticModule", translateToLocal("machine.aic.exoticmodule.name"))
                .getStackForm(1L));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICExoticModule.get(1));

        MTItemList.MTBabyAssembler.set(
            new MTBabyAssembler(MT_ID + 85, "MTBabyAssembler", translateToLocal("machine.babyassembler.name"))
                .getStackForm(1L));
        brandAsModuleProject(MTItemList.MTBabyAssembler);

        MTItemList.MTAICAssemblyModule.set(
            new MTAICAssemblyModule(MT_ID + 86, "AICAssemblyModule", translateToLocal("machine.aic.assembly.name"))
                .getStackForm(1));
        MTItemList.MTProcessingModuleHatch.set(
            new MTProcessingModuleHatch(
                MT_ID + 87,
                "ProcessingModuleHatch",
                translateToLocal("machine.aic.processingmodulehatch.name")).getStackForm(1));
        MTItemList.MTAssemblyUplinkHatch.set(
            new MTAssemblyUplinkHatch(
                MT_ID + 88,
                "AssemblyUplinkHatch",
                translateToLocal("machine.aic.assemblyuplink.name")).getStackForm(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICAssemblyModule.get(1));

        MTItemList.MTAICPrecisionFormingModule.set(
            new MTAICPrecisionFormingModule(
                MT_ID + 89,
                "AICPrecisionFormingModule",
                translateToLocal("machine.aic.forming.name")).getStackForm(1));
        MTItemList.MTAICContinuousChemicalModule.set(
            new MTAICContinuousChemicalModule(
                MT_ID + 90,
                "AICContinuousChemicalModule",
                translateToLocal("machine.aic.chemical.name")).getStackForm(1));
        MTItemList.MTAICPhaseSeparationModule.set(
            new MTAICPhaseSeparationModule(
                MT_ID + 91,
                "AICPhaseSeparationModule",
                translateToLocal("machine.aic.separation.name")).getStackForm(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICPrecisionFormingModule.get(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICContinuousChemicalModule.get(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICPhaseSeparationModule.get(1));
        MTItemList.MTAICParticleCaptureModule.set(
            new MTAICParticleCaptureModule(
                MT_ID + 92,
                "AICParticleCaptureModule",
                translateToLocal("machine.aic.particle.name")).getStackForm(1));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTAICParticleCaptureModule.get(1));

        // Module hatches: speed, EU discount and parallel control, one variant per tier IV..MAX. IDs go out per family
        // so a tier can be added without shifting the others; no author name - the brand line is the modular look.
        for (int i = 0; i < MTItemList.SPEED_MODULES.length; i++) {
            int tier = IMTModule.MIN_TIER + i;
            String tierName = GTValues.VN[tier];
            MTItemList item = MTItemList.SPEED_MODULES[i];
            item.set(
                new MTModuleSpeedHatch(
                    MT_ID + 40 + i,
                    "MTModuleSpeedHatch_" + tierName,
                    translateToLocal("machine.module.speed.name") + " (" + tierName + ")",
                    tier).getStackForm(1L));
            brandAsModuleProject(item);
        }

        for (int i = 0; i < MTItemList.EU_MODULES.length; i++) {
            int tier = IMTModule.MIN_TIER + i;
            String tierName = GTValues.VN[tier];
            MTItemList item = MTItemList.EU_MODULES[i];
            item.set(
                new MTModuleEuHatch(
                    MT_ID + 50 + i,
                    "MTModuleEuHatch_" + tierName,
                    translateToLocal("machine.module.eu.name") + " (" + tierName + ")",
                    tier).getStackForm(1L));
            brandAsModuleProject(item);
        }

        for (int i = 0; i < MTItemList.PARALLEL_MODULES.length; i++) {
            int tier = IMTModule.MIN_TIER + i;
            String tierName = GTValues.VN[tier];
            MTItemList item = MTItemList.PARALLEL_MODULES[i];
            item.set(
                new MTModuleParallelHatch(
                    MT_ID + 60 + i,
                    "MTModuleParallelHatch_" + tierName,
                    translateToLocal("machine.module.parallel.name") + " (" + tierName + ")",
                    tier).getStackForm(1L));
            brandAsModuleProject(item);
        }

        // Transcendent Metal fuel rods: GT items, not MessTech machines; their damage value is the fuel state (0..99),
        // hence the wildcard damage matching every state, exactly like the piggy. Their "Add by:" line has no author
        // name; the word wears the sprite-matching animation (MTFuelRodItemRenderer tumbles the icon likewise).
        for (ItemStack rod : new ItemStack[] {
            new ItemStack(MTItems.rodTranscendentMetal, 1, OreDictionary.WILDCARD_VALUE),
            new ItemStack(MTItems.rodTranscendentMetal2, 1, OreDictionary.WILDCARD_VALUE),
            new ItemStack(MTItems.rodTranscendentMetal4, 1, OreDictionary.WILDCARD_VALUE),
            new ItemStack(MTItems.rodTranscendentMetalDepleted, 1, OreDictionary.WILDCARD_VALUE),
            new ItemStack(MTItems.rodTranscendentMetalDepleted2, 1, OreDictionary.WILDCARD_VALUE),
            new ItemStack(MTItems.rodTranscendentMetalDepleted4, 1, OreDictionary.WILDCARD_VALUE) }) {
            MTAnimatedTooltipHandler.addAnimatedText(
                rod,
                () -> translateToLocal("messTech.addBy"),
                () -> translateToLocal("messtech.nuclearTech"),
                AuthorDynamic.TRANSCENDENT_METAL);
        }

        MTSteamRegistration.loadMachines();

        MTFTLCultivationCenter.set(
            new MTFTLCultivationCenter(
                32530,
                "MTFTLCultivationCenter",
                translateToLocal("machine.ftlcultivation.name")));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTFTLCultivationCenter.get(1));
        // Same availability as KubaTech's EEC. Its GUI and powered spawner are not safe to load without these mods.
        if (Mods.MobsInfo.isModLoaded() && Mods.EnderIO.isModLoaded()) {
            MTChaosEvolutionChamber.set(
                new MTChaosEvolutionChamber(
                    32531,
                    "MTChaosEvolutionChamber",
                    translateToLocal("machine.chaosevolution.name")));
            AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTChaosEvolutionChamber.get(1));
        }
        MTLargeCircuitAssemblyChamber.set(
            new MTLargeCircuitAssemblyChamber(
                32532,
                "MTLargeCircuitAssemblyChamber",
                translateToLocal("machine.megacircuit.name")));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTLargeCircuitAssemblyChamber.get(1));
        // Preserve the original ID and registry name for existing extended-height saves.
        if (Config.general.ENABLE_EXTENDED_HEIGHT) {
            MTItemList.MTTardisBox.set(MTTardisBox.legacy(32533));
            AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTTardisBox.get(1));
        }
        MTItemList.MTTardisBoxStandard.set(MTTardisBox.standard(32534));
        AuthorDynamic.registerOn(AuthorDynamic.author_czqwq(), MTItemList.MTTardisBoxStandard.get(1));

        // Populate after the machines are set so the NEI handler can reference the catalyst.
        MTRecipeMaps.populateNanoScaleFoundryRecipes();
        MTRecipeMaps.populateOneStepCircuitPoolRecipes();
    }

    /**
     * Gives a registered machine the modular brand line, {@code Add by: ModularProject}, in the look of
     * {@link com.MessTech.common.util.MTModuleProjectText}: modules powered up one by one, chip row of
     * {@code MTModuleProjectTextRenderer} under the letters. It stands where {@link AuthorDynamic#registerOn} would put
     * the author, so a modular machine names the rack.
     *
     * @param item a machine whose stack has already been set
     */
    private static void brandAsModuleProject(MTItemList item) {
        AuthorDynamic
            .registerAddon(AuthorDynamic.MODULE_PROJECT, () -> translateToLocal("messtech.moduleProject"), item.get(1));
    }
}
