package com.MessTech.common.items;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import com.MessTech.common.util.Utils;
import com.MessTech.init.MessTech;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

@SuppressWarnings("SpellCheckingInspection")
public enum MTItemList {

    MTDTPF,
    MTPatternIntegrationCore,
    MTMachinePatternInputAssembly,
    MTMachinePatternInputBus,
    /** 集成工业系统 (Automated Industry Complex, AIC): UXV 级多方块，结构阶段骨架。 */
    MTAIC,
    /** AIC 等离子模块（神锻等离子模块结构/配方，INT 并行 + 无线 + 固定 1s）。 */
    MTAICPlasmaModule,
    MTAICAssemblyModule,
    MTAICPrecisionFormingModule,
    MTAICContinuousChemicalModule,
    MTAICPhaseSeparationModule,
    MTAICParticleCaptureModule,
    MTProcessingModuleHatch,
    MTAssemblyUplinkHatch,
    /** AIC 奇异模块（神锻奇异模块结构；电路板 1/2 选择磁物质/简并态）。 */
    MTAICExoticModule,
    MTComputingCenter,
    MTHatchRack,
    MTResearchHolder,
    MTAssFactory,
    AssMatrixBlock,
    AdvAssMatrixBlock,
    SpaceModulePumpInfinity,
    SpaceModuleMinerInfinity,
    SpaceModuleAssemblerInfinity,
    SpaceModuleApiaryMK1,
    SpaceModuleApiaryMK2,
    SpaceModuleApiaryMK3,
    SpaceModuleApiaryMK4,
    /** The rebuilt Space Elevator: single 95 x 122 x 78 structure, 64 module bays. */
    MTSpaceElevator,
    MTNQDAFReactor,
    MTInventoryInputBusME,
    MTInventoryInputHatchME,
    MTWirelessVacuumConveyorInput,
    MTWirelessVacuumConveyorOutput,
    MTWirelessBeamlineInput,
    MTWirelessBeamlineOutput,
    MTWirelessBeamlineAdvancedOutput,
    MTNanoScaleFoundry,
    MTDBBFurnace,
    BosesCraftingArray,
    MTReactor,
    MTReactorLegacy,
    MTReactorAccessHatch_EV,
    MTReactorAccessHatch_IV,
    MTReactorAccessHatch_LuV,
    MTReactorAccessHatch_ZPM,
    MTReactorAccessHatch_UV,
    MTReactorAccessHatch_UHV,
    MTReactorAccessHatch_UEV,
    MTReactorAccessHatch_UIV,
    MTReactorHeatHatch_EV,
    MTReactorHeatHatch_IV,
    MTReactorHeatHatch_LuV,
    MTReactorHeatHatch_ZPM,
    MTReactorHeatHatch_UV,
    MTReactorHeatHatch_UHV,
    MTReactorHeatHatch_UEV,
    MTReactorHeatHatch_UIV,
    MTReactorCoolantInputHatch,
    MTReactorHotCoolantOutputHatch,
    MTChemicalTwister,
    MTChemicalTwisterLegacy,
    /** The comb processing module (蜂窝处理模块): non-consumed catalyst of the Chemical Twister's mode 2. */
    MTCombProcessingModule,
    MTHugeChemicalReactor,
    /** Comprehensive Mining Plant (综合采掘工厂), ported from Elinar's verification mod. */
    MTComprehensiveMiningPlant,
    MTModuleSpeed_IV,
    MTModuleSpeed_LuV,
    MTModuleSpeed_ZPM,
    MTModuleSpeed_UV,
    MTModuleSpeed_UHV,
    MTModuleSpeed_UEV,
    MTModuleSpeed_UIV,
    MTModuleSpeed_UMV,
    MTModuleSpeed_UXV,
    MTModuleSpeed_MAX,
    MTModuleEu_IV,
    MTModuleEu_LuV,
    MTModuleEu_ZPM,
    MTModuleEu_UV,
    MTModuleEu_UHV,
    MTModuleEu_UEV,
    MTModuleEu_UIV,
    MTModuleEu_UMV,
    MTModuleEu_UXV,
    MTModuleEu_MAX,
    MTModuleParallel_IV,
    MTModuleParallel_LuV,
    MTModuleParallel_ZPM,
    MTModuleParallel_UV,
    MTModuleParallel_UHV,
    MTModuleParallel_UEV,
    MTModuleParallel_UIV,
    MTModuleParallel_UMV,
    MTModuleParallel_UXV,
    MTModuleParallel_MAX,
    /** The game console (游戏机): runs a copy of DOOM in its own window. */
    GameConsole,
    /** The Ultimate Pattern Terminal part (终极样板编码终端). */
    UltimatePatternTerminal,
    /** Large Processing Factory (大型加工厂). */
    MTLargeProcessingFactory,
    /** Large Essentia Generator (大型源质发电机). */
    MTLargeEssentiaGenerator,
    /** Small Essentia Smeltery (小型源质冶炼厂). */
    MTSmallEssentiaSmeltery,
    /** Small Molecular Arcane Assembler (小型分子奥术装配室). */
    MTSmallMolecularArcaneAssembler,
    /** Pattern access hatch of the Small Molecular Arcane Assembler (样板访问仓). */
    MTPatternAccessHatch,
    /** Essentia input hatch block of the LEG (源质输入仓). */
    MTEssentiaHatch,
    /** ME essentia input hatch block of the LEG (ME 源质输入仓); only set when Thaumic Energistics is loaded. */
    MTEssentiaHatchME,
    /** ME essentia output hatch block of the Small Essentia Smeltery (ME 源质输出仓); only set with ThE. */
    MTEssentiaOutputHatchME,
    /** 协议核心 (Protocol Core): the beacon-tower that turns the placer's wireless EU into wired power for the team. */
    MTProtocolCore,

    /** LEG upgrade item (源质发电机升级), 10 metadata values. */
    MTEssentiaUpgrade,
    MTBabyAssembler,

    MTSteamExtruder,
    MTSteamBender,
    MTSteamAssembler,
    MTSteamCircuitAssembler,
    MTSteamLathe,
    MTSteamCutter,
    MTSteamExtractor,
    MTSteamFluidExtractor,
    MTSteamForgeHammer,
    MTSteamMacerator,
    MTSteamAlloySmelter,
    MTSteamChemicalBath,
    MTSteamFluidSolidifier,
    MTSteamSifter,
    MTSteamThermalCentrifuge,
    MTSteamCentrifuge,
    MTSteamFluidHeater,
    MTSteamCompressor,
    MTSteamFurnace,
    MTSteamOreWasher,
    MTLargeSteamInputHatch,
    MTHugeSteamInputHatch,
    MTSteamBoilerBronze,
    MTSteamBoilerSteel,
    MTSteamBoilerStainlessSteel,
    MTSteamBoilerTitanium,
    MTSteamBoilerTungstenSteel,
    MTSteamOutputHatch,
    MTSteamWirelessUploadHatch,
    MTSteamWirelessDownloadHatch,

    MTOmegaHadronCollider,
    MTOmegaCollisionCell,
    MTOmegaAutoReturnUpgrade,

    MTFTLCultivationCenter,
    MTChaosEvolutionChamber,
    MTLargeCircuitAssemblyChamber,
    MTTardisBox,
    MTTardisBoxStandard;

    /** Reactor access hatches ordered EV..UIV (index {@code tier - MTReactorAccessHatch.MIN_TIER}). */
    public static final MTItemList[] REACTOR_ACCESS_HATCHES = { MTReactorAccessHatch_EV, MTReactorAccessHatch_IV,
        MTReactorAccessHatch_LuV, MTReactorAccessHatch_ZPM, MTReactorAccessHatch_UV, MTReactorAccessHatch_UHV,
        MTReactorAccessHatch_UEV, MTReactorAccessHatch_UIV };

    /** Reactor heat control hatches ordered EV..UIV (index {@code tier - MTReactorHeatHatch.MIN_TIER}). */
    public static final MTItemList[] REACTOR_HEAT_HATCHES = { MTReactorHeatHatch_EV, MTReactorHeatHatch_IV,
        MTReactorHeatHatch_LuV, MTReactorHeatHatch_ZPM, MTReactorHeatHatch_UV, MTReactorHeatHatch_UHV,
        MTReactorHeatHatch_UEV, MTReactorHeatHatch_UIV };

    /**
     * Reactor coolant pair of the fluid ("wet") mode: cold coolant in ({@code MTReactorCoolantInputHatch}), hot coolant
     * out ({@code MTReactorHotCoolantOutputHatch}). Not a tier family - one variant each at EV, see the hatch classes -
     * so this is only the two entries that share a recipe.
     */
    public static final MTItemList[] REACTOR_FLUID_HATCHES = { MTReactorCoolantInputHatch,
        MTReactorHotCoolantOutputHatch };

    /** Speed modules ordered IV..MAX (index {@code tier - IMTModule.MIN_TIER}). */
    public static final MTItemList[] SPEED_MODULES = { MTModuleSpeed_IV, MTModuleSpeed_LuV, MTModuleSpeed_ZPM,
        MTModuleSpeed_UV, MTModuleSpeed_UHV, MTModuleSpeed_UEV, MTModuleSpeed_UIV, MTModuleSpeed_UMV, MTModuleSpeed_UXV,
        MTModuleSpeed_MAX };

    /** EU discount modules ordered IV..MAX (index {@code tier - IMTModule.MIN_TIER}). */
    public static final MTItemList[] EU_MODULES = { MTModuleEu_IV, MTModuleEu_LuV, MTModuleEu_ZPM, MTModuleEu_UV,
        MTModuleEu_UHV, MTModuleEu_UEV, MTModuleEu_UIV, MTModuleEu_UMV, MTModuleEu_UXV, MTModuleEu_MAX };

    /** Parallel control modules ordered IV..MAX (index {@code tier - IMTModule.MIN_TIER}). */
    public static final MTItemList[] PARALLEL_MODULES = { MTModuleParallel_IV, MTModuleParallel_LuV,
        MTModuleParallel_ZPM, MTModuleParallel_UV, MTModuleParallel_UHV, MTModuleParallel_UEV, MTModuleParallel_UIV,
        MTModuleParallel_UMV, MTModuleParallel_UXV, MTModuleParallel_MAX };

    private boolean mHasNotBeenSet;
    private boolean mDeprecated;
    private boolean mWarned;
    private ItemStack mStack;

    MTItemList() {
        mHasNotBeenSet = true;
    }

    MTItemList(boolean aDeprecated) {
        if (aDeprecated) {
            mDeprecated = true;
            mHasNotBeenSet = true;
        }
    }

    public int getMeta() {
        return mStack.getItemDamage();
    }

    public MTItemList set(Item aItem) {
        mHasNotBeenSet = false;
        if (aItem == null) return this;
        ItemStack aStack = new ItemStack(aItem, 1, 0);
        mStack = Utils.copyAmount(1, aStack);
        return this;
    }

    public MTItemList set(ItemStack aStack) {
        if (aStack != null) {
            mHasNotBeenSet = false;
            mStack = Utils.copyAmount(1, aStack);
        }
        return this;
    }

    public MTItemList set(IMetaTileEntity metaTileEntity) {
        if (metaTileEntity == null) throw new IllegalArgumentException("Invalid Meta Tile Entity");
        set(metaTileEntity.getStackForm(1L));
        return this;
    }

    public boolean hasBeenSet() {
        return !mHasNotBeenSet;
    }

    public ItemStack getInternalStack_unsafe() {
        return mStack;
    }

    public Item getItem() {
        sanityCheck();
        if (Utils.isStackInvalid(mStack)) return null;
        return mStack.getItem();
    }

    public Block getBlock() {
        sanityCheck();
        return Block.getBlockFromItem(getItem());
    }

    public ItemStack get(int aAmount, Object... aReplacements) {
        sanityCheck();
        if (Utils.isStackInvalid(mStack)) {
            MessTech.LOG.error("Object in the ItemList is null at:");
        }
        return Utils.copyAmount(aAmount, mStack);
    }

    private void sanityCheck() {
        if (mHasNotBeenSet)
            throw new IllegalAccessError("The Enum '" + name() + "' has not been set to an Item at this time!");
        if (mDeprecated && !mWarned) {
            new Exception(this + " is now deprecated").printStackTrace();
            // warn only once
            mWarned = true;
        }
    }
}
