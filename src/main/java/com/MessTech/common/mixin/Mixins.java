package com.MessTech.common.mixin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.Side;

/**
 * Registry of MessTech mixins: the late loader asks this enum which mixin classes to apply for the loaded mods
 * (the GTNH FMusic pattern).
 */
@SuppressWarnings("unused")
public enum Mixins {

    TRANSCENDENT_CIRCUITS(new MixinClass("CircuitComponentInvoker").setClass("CircuitComponentInvoker")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.GREGTECH),
        new MixinClass("MixinCircuitComponent_Transcendent").setClass("MixinCircuitComponent_Transcendent")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.GREGTECH)),

    TARDIS_PREVIEW(new MixinClass("MixinGuiMultiblockHandler_Tardis").setClass("MixinGuiMultiblockHandler_Tardis")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.BLOCK_RENDERER)
        .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinBRUtil_Tardis").setClass("MixinBRUtil_Tardis")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.BLOCK_RENDERER)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    STEAM_DOWNLINK(new MixinClass("MixinSteamMultiBlock_Downlink").setClass("MixinSteamMultiBlock_Downlink")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.GREGTECH)),

    MACHINE_PATTERN_RECIPE_MAP(
        new MixinClass("MixinInterfaceTracker_PatternCore").setClass("MixinInterfaceTracker_PatternCore")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinInterfaceTerminal_PatternCore").setClass("MixinInterfaceTerminal_PatternCore")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinInterfaceTerminalEntry_PatternCore").setClass("MixinInterfaceTerminalEntry_PatternCore")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinPatternOptimizer_CoreMapping").setClass("MixinPatternOptimizer_CoreMapping")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinPatternContainer_RecipeMap").setClass("MixinPatternContainer_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinPatternTerminal_RecipeMap").setClass("MixinPatternTerminal_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinPatternEncoding_RecipeMap").setClass("MixinPatternEncoding_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinNEEPatternPacket_RecipeMap").setClass("MixinNEEPatternPacket_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.NOT_ENOUGH_ENERGISTICS),
        new MixinClass("MixinNEEPatternHandler_RecipeMap").setClass("MixinNEEPatternHandler_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.NOT_ENOUGH_ENERGISTICS),
        new MixinClass("MixinNEEPatternTransfer_RecipeMap").setClass("MixinNEEPatternTransfer_RecipeMap")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.NOT_ENOUGH_ENERGISTICS)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    MACHINE_PATTERN_BATCH(
        new MixinClass("MixinCraftingCPU_MachinePatternBatch").setClass("MixinCraftingCPU_MachinePatternBatch")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addExcludedMod(TargetMod.PROGRAMMABLE_HATCHES),
        new MixinClass("MixinCraftingTaskProgress_PatternBatch").setClass("MixinCraftingTaskProgress_PatternBatch")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addExcludedMod(TargetMod.PROGRAMMABLE_HATCHES)),

    ENDER_ESSENTIA_CONDUIT(new MixinClass("MixinConduitBundle_Essentia").setClass("MixinConduitBundle_Essentia")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.ENDER_IO)
        .addTargetMod(TargetMod.THAUMCRAFT),
        new MixinClass("MixinConduitOffsets_Essentia").setClass("MixinConduitOffsets_Essentia")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.ENDER_IO)
            .addTargetMod(TargetMod.THAUMCRAFT),
        new MixinClass("MixinConduitTabFactory_Essentia").setClass("MixinConduitTabFactory_Essentia")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.ENDER_IO)
            .addTargetMod(TargetMod.THAUMCRAFT)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinGuiExternalConnection_Essentia").setClass("MixinGuiExternalConnection_Essentia")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.ENDER_IO, TargetMod.THAUMCRAFT, TargetMod.NOT_ENOUGH_ITEMS)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    ASSEMBLY_ME_TRANSACTION(
        new MixinClass("MixinMEHatch_AssemblyTransaction").setClass("MixinMEHatch_AssemblyTransaction")
            .setPhase(Phase.LATE)),

    ASSEMBLY_STRUCTURE_CAPTURE(new MixinClass("MixinMTEEnhancedMultiBlockBase_AssemblyCapture")
        .setClass("MixinMTEEnhancedMultiBlockBase_AssemblyCapture")
        .setPhase(Phase.LATE)),

    /** AppleCore is a required dependency. Its public setters use generated FoodStats accessors. */
    NOURISHMENT_MUTATORS(
        new MixinClass("MixinAppleCoreMutator_Nourishment").setClass("MixinAppleCoreMutator_Nourishment")
            .setPhase(Phase.LATE)),

    /**
     * Makes Spice of Life treat every distinct mess food (i.e. every ordered ingredient list) as a separate food.
     * Applied only when Spice of Life is present.
     */
    SPICE_OF_LIFE_FOOD_IDENTITY(new MixinClass("MixinFoodEaten").setClass("MixinFoodEaten")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.SPICE_OF_LIFE),
        new MixinClass("MixinFoodHistory").setClass("MixinFoodHistory")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.SPICE_OF_LIFE)),

    /**
     * Raises the ceiling of vanilla's "moved too quickly!" server-side speed check
     * ({@code NetHandlerPlayServer#processPlayer}) from {@code Config.general.MOVED_TOO_QUICKLY_THRESHOLD}. The target
     * is
     * vanilla, so there is no mod to gate on and the mixin always applies - values at or below vanilla's 100.0 hand the
     * constant straight back. See {@code MixinNetHandlerPlayServer_MovedTooQuickly} for why it coexists with
     * Hodgepodge's own mixin on the same constant instead of replacing it.
     */
    MOVED_TOO_QUICKLY_THRESHOLD(new MixinClass("MixinNetHandlerPlayServer_MovedTooQuickly")
        .setClass("MixinNetHandlerPlayServer_MovedTooQuickly")
        .setPhase(Phase.LATE)),

    /**
     * NEI's formatted input field: keeps editable effect declarations and draws through the vanilla input renderer.
     * (Angelica's batching font renderer is mixed in from the early config instead - see
     * {@code MixinBatchingFontRenderer_TextEffect}.)
     */
    NEI_TEXT_EFFECTS(new MixinClass("MixinFormattedTextField_TextEffect").setClass("MixinFormattedTextField_TextEffect")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.NOT_ENOUGH_ITEMS)),

    CHAOS_METEOR_PAGES(new MixinClass("MixinNEIMeteorRecipeHandler").setClass("MixinNEIMeteorRecipeHandler")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.BLOOD_MAGIC, TargetMod.NOT_ENOUGH_ITEMS)
        .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    YSMU_ANGEL_WINGS(new MixinClass("MixinGeoReplacedEntityRenderer_AngelWings")
        .setClass("MixinGeoReplacedEntityRenderer_AngelWings")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.YSMU)
        .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    /** Exact totals across normal AE inventories; each extraction and AE's public quantity stay within long. */
    AE_AGGREGATE_COUNTS(new MixinClass("MixinAEStack_LargeCount").setClass("MixinAEStack_LargeCount")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEItemStack_LargeCount").setClass("MixinAEItemStack_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEFluidStack_LargeCount").setClass("MixinAEFluidStack_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEItemList_LargeCount").setClass("MixinAEItemList_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEFluidList_LargeCount").setClass("MixinAEFluidList_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEPlatform_QuantityDivision").setClass("MixinAEPlatform_QuantityDivision")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEPlatform_InventoryChanges").setClass("MixinAEPlatform_InventoryChanges")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinAEItemSorters_LargeCount").setClass("MixinAEItemSorters_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinAEStack_LargeCountRender").setClass("MixinAEStack_LargeCountRender")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinAEItemRepo_LargeCount").setClass("MixinAEItemRepo_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side())),
        new MixinClass("MixinAEGuiMEMonitorable_LargeCount").setClass("MixinAEGuiMEMonitorable_LargeCount")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2)
            .addCondition(Side.CLIENT.equals(FMLLaunchHandler.side()))),

    /**
     * The ultra dense AE2 content (超致密ME控制器 / 超致密ME中子注入控制器 / 超致密压缩ME线缆 / 压缩ME玻璃线缆):
     * AE2 natively caps a cable node at 8 or 32 channels and every controller face at 32 channels, so the requested
     * 1024 / 2.1G values need these two facts changed. See {@code docs/ultra-ae2.md}.
     * <ul>
     * <li>{@code MixinGridNode_ChannelCapacity}: a node whose machine implements {@code IMTChannelCapacity} reports its
     * own capacity from {@code GridNode#getMaxChannels}.</li>
     * <li>{@code MixinPathingCalculation_UltraDense} / {@code MixinControllerFace_UltraDense}: a pathing run over a
     * grid
     * containing an ultra dense controller gives the controller faces {@code Integer.MAX_VALUE} channels.</li>
     * </ul>
     * AE2 is a hard dependency of this mod, but the target-mod condition keeps the mixins off if a pack ever drops it.
     */
    ULTRA_AE2(new MixinClass("MixinGridNode_ChannelCapacity").setClass("MixinGridNode_ChannelCapacity")
        .setPhase(Phase.LATE)
        .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinPathingCalculation_UltraDense").setClass("MixinPathingCalculation_UltraDense")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2),
        new MixinClass("MixinControllerFace_UltraDense").setClass("MixinControllerFace_UltraDense")
            .setPhase(Phase.LATE)
            .addTargetMod(TargetMod.APPLIED_ENERGISTICS2));

    private final MixinClass[] MIXIN_CLASS;
    private final Supplier<Boolean> shouldApplyThisMixinGroup;

    Mixins(MixinClass... MIXIN_CLASS) {
        this(() -> true, MIXIN_CLASS);
    }

    Mixins(Supplier<Boolean> shouldApplyThisMixinGroup, MixinClass... MIXIN_CLASS) {
        this.MIXIN_CLASS = MIXIN_CLASS;
        this.shouldApplyThisMixinGroup = shouldApplyThisMixinGroup;
    }

    public static List<String> getLateMixins(Set<String> loadedMods) {
        List<String> mixins = new ArrayList<>();
        for (Mixins value : values()) {
            if (!value.shouldApplyThisMixinGroup.get()) continue;
            for (MixinClass mixinClass : value.MIXIN_CLASS) {
                if (mixinClass.mClass.equals(MixinClass.ERROR)) continue;
                if (!mixinClass.phase.equals(Phase.LATE)) continue;
                if (!mixinClass.classPredicate.test(mixinClass)) continue;
                if (!loadedMods.containsAll(
                    mixinClass.targetMods.stream()
                        .map(TargetMod::getModId)
                        .collect(Collectors.toSet())))
                    continue;
                if (mixinClass.excludedMods.stream()
                    .map(TargetMod::getModId)
                    .anyMatch(loadedMods::contains)) continue;
                mixins.add(mixinClass.getMixinClassPath());
            }
        }
        return mixins;
    }

    enum Phase {
        LATE,
        EARLY,
        ERROR_PHASE
    }

    static class MixinClass {

        static final String ERROR = "MessTech_MIXIN_ERROR";

        final String id;
        String mClass = ERROR;
        Phase phase = Phase.ERROR_PHASE;
        List<TargetMod> targetMods = new ArrayList<>();
        List<TargetMod> excludedMods = new ArrayList<>();
        Predicate<MixinClass> classPredicate = mixinClass -> true;

        MixinClass(String id) {
            this.id = id;
        }

        MixinClass setClass(String mClass) {
            this.mClass = mClass;
            return this;
        }

        MixinClass setPhase(Phase phase) {
            this.phase = phase;
            return this;
        }

        String getMixinClassPath() {
            return mClass;
        }

        MixinClass addTargetMod(TargetMod... targetMod) {
            targetMods.addAll(Arrays.asList(targetMod));
            return this;
        }

        MixinClass addExcludedMod(TargetMod... targetMod) {
            excludedMods.addAll(Arrays.asList(targetMod));
            return this;
        }

        MixinClass addCondition(boolean condition) {
            classPredicate = classPredicate.and(mixinClass -> condition);
            return this;
        }
    }
}
