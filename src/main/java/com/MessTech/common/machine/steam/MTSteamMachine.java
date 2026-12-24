package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlocksTiered;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofChain;
import static gregtech.api.GregTechAPI.sBlockCasings1;
import static gregtech.api.GregTechAPI.sBlockCasings2;
import static gregtech.api.GregTechAPI.sBlockCasings3;
import static gregtech.api.GregTechAPI.sBlockFrames;
import static gregtech.api.GregTechAPI.sBlockMetal6;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.OutputBus;
import static gregtech.api.enums.HatchElement.OutputHatch;
import static gregtech.api.util.GTRecipeConstants.CLEANROOM;
import static gregtech.api.util.GTRecipeConstants.COMPRESSION_TIER;
import static gregtech.api.util.GTRecipeConstants.LOW_GRAVITY;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static gregtech.api.util.GTStructureUtility.chainAllGlasses;
import static gregtech.api.util.GTStructureUtility.ofAnyWater;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.GTMod;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.ICleanroom;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.objects.overclockdescriber.OverclockDescriber;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import gregtech.nei.RecipeDisplayInfo;

/** A single controller per recipe map. Its physical components determine the pressure tier. */
@IMetaTileEntity.SkipGenerateDescription
public final class MTSteamMachine extends MTSteamMultiBlockBase<MTSteamMachine> implements ISurvivalConstructable {

    private static final String MAIN = "main";
    private static final Map<MTSteamMachineType, IStructureDefinition<MTSteamMachine>> STRUCTURES = new EnumMap<>(
        MTSteamMachineType.class);
    private final MTSteamMachineType type;
    private int structureTier;
    private int recipeTier = 1;
    private ItemEjectionHelper pendingItemOutput;

    public MTSteamMachine(int id, String name, String regionalName, MTSteamMachineType type) {
        super(id, name, regionalName);
        this.type = type;
        restrictWasherAlignment();
    }

    private MTSteamMachine(String name, MTSteamMachineType type) {
        super(name);
        this.type = type;
        restrictWasherAlignment();
    }

    private void restrictWasherAlignment() {
        if (type == MTSteamMachineType.ORE_WASHER) {
            setAlignmentLimits(
                (direction, rotation, flip) -> direction.offsetY == 0 && rotation.isNotRotated()
                    && !flip.isVerticallyFliped());
        }
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTSteamMachine(mName, type);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return switch (type) {
            case EXTRUDER, ALLOY_SMELTER -> SoundResource.IC2_MACHINES_INDUCTION_LOOP;
            case BENDER -> SoundResource.GTCEU_LOOP_MOTOR;
            case ASSEMBLER -> SoundResource.GTCEU_LOOP_ASSEMBLER;
            case CIRCUIT_ASSEMBLER -> SoundResource.GT_MACHINES_MULTI_PRECISE_LOOP;
            case LATHE -> SoundResource.GT_MACHINES_MULTI_LATHE_LOOP;
            case CUTTER -> SoundResource.GT_MACHINES_CUTTING_MACHINE_LOOP;
            case EXTRACTOR -> SoundResource.GTCEU_LOOP_PUMP;
            case FLUID_EXTRACTION -> SoundResource.GT_MACHINES_WATER_PUMP_LOOP;
            case HAMMER -> SoundResource.GTCEU_LOOP_FORGE_HAMMER;
            case MACERATOR -> SoundResource.GTCEU_LOOP_MACERATOR;
            case CHEMICAL_BATH -> SoundResource.GTCEU_LOOP_BATH;
            case FLUID_SOLIDIFIER -> SoundResource.GTCEU_LOOP_COOLING;
            case SIFTER -> SoundResource.GT_MACHINES_SIFTER_LOOP;
            case THERMAL_CENTRIFUGE -> SoundResource.GT_MACHINES_THERMAL_CENTRIFUGE_LOOP;
            case CENTRIFUGE -> SoundResource.GT_MACHINES_STEAM_CENTRIFUGE_LOOP;
            case FLUID_HEATER -> SoundResource.GTCEU_LOOP_BOILER;
            case COMPRESSOR -> SoundResource.GTCEU_LOOP_COMPRESSOR;
            case FURNACE -> SoundResource.GTCEU_LOOP_FURNACE;
            case ORE_WASHER -> SoundResource.GT_MACHINES_STEAM_WASHER_LOOP;
        };
    }

    @Override
    public String getMachineType() {
        return translateToLocal("messtech.machine.steam." + type.key + ".name");
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return type.recipeMap;
    }

    @Override
    public int getMaxParallelRecipes() {
        return isHighPressure() ? type.steelParallel : type.bronzeParallel;
    }

    @Override
    public int getTierRecipes() {
        return recipeTier;
    }

    @Override
    protected boolean isHighPressure() {
        return structureTier == 2;
    }

    @Override
    public byte getUpdateData() {
        return (byte) structureTier;
    }

    @Override
    public void onValueUpdate(byte tier) {
        structureTier = tier;
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        tag.setByte("mtSteamPressure", (byte) structureTier);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        structureTier = tag.getByte("mtSteamPressure");
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTSteamMachineGui(this);
    }

    @Override
    protected IIconContainer getActiveOverlay() {
        return MTSteamMachineFaces.of(type).active;
    }

    @Override
    protected IIconContainer getInactiveOverlay() {
        return MTSteamMachineFaces.of(type).idle;
    }

    @Override
    protected IIconContainer getActiveGlowOverlay() {
        return MTSteamMachineFaces.of(type).activeGlow;
    }

    @Override
    protected IIconContainer getInactiveGlowOverlay() {
        return MTSteamMachineFaces.of(type).idleGlow;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        String casing = translateToLocal("gt.mbtt.structure.any_normal_casing");
        MultiblockTooltipBuilder tooltip = new MultiblockTooltipBuilder().addMachineType(getMachineType())
            .addInfo(translateToLocal("messtech.steam.tooltip.desc"))
            .addInfo(translateToLocal("messtech.steam.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("messtech.steam.tooltip.tiers.header"))
            .addInfo(translateToLocalFormatted("messtech.steam.tooltip.tiers.bronze", type.bronzeParallel))
            .addInfo(translateToLocalFormatted("messtech.steam.tooltip.tiers.steel", type.steelParallel))
            .addInfo(translateToLocalFormatted("messtech.steam.tooltip.tiers.voltage", GTValues.VN[type.maxTier]))
            .addSeparator()
            .addInfo(translateToLocal("messtech.steam.tooltip.power.header"))
            .addInfo(translateToLocal("messtech.steam.tooltip.power.hatches"))
            .addInfo(translateToLocal("messtech.steam.tooltip.power.overclock"))
            .addInfo(translateToLocal("messtech.steam.tooltip.power.throughput"))
            .addSeparator()
            .addInfo(translateToLocal("messtech.steam.tooltip.details"))
            .addInfo(translateToLocal("messtech.steam.tooltip.details.hint"))
            .beginStructureBlock(type.width, type.height, type.depth, false)
            .addController(translateToLocal("gt.mbtt.structure.front_center_2nd_layer"))
            .addSteamHatch("1+", casing, 1)
            .addMiscHatch("1+", translateToLocal("messtech.steam.structure.input"), casing, 1)
            .addMiscHatch("1+", translateToLocal("messtech.steam.structure.output"), casing, 1)
            .addStructureInfo(translateToLocal("messtech.steam.structure.grades"));
        int[] counts = new int[128];
        for (String[] slice : type.shape) {
            for (String row : slice) {
                for (int index = 0; index < row.length(); index++) counts[row.charAt(index)]++;
            }
        }
        for (char part : "CFGPHMVW".toCharArray()) {
            if (counts[part] > 0) {
                tooltip.addCasing(
                    Integer.toString(counts[part]),
                    translateToLocal("messtech.steam.structure." + part),
                    false);
            }
        }
        return tooltip.addMasterChannel(translateToLocal("channels.gregtech.master.structuretier"))
            .toolTipFinisher();
    }

    /** The stock steam describer hides every recipe above LV and converts the consumption to steam twice. */
    @Override
    public OverclockDescriber getOverclockDescriber() {
        return new OverclockDescriber((byte) type.maxTier) {

            @Override
            public String getTierString() {
                return translateToLocalFormatted("messtech.steam.nei.tier", GTValues.VN[tier]);
            }

            @Override
            public OverclockCalculator createCalculator(OverclockCalculator template, GTRecipe recipe) {
                return OverclockCalculator.ofNoOverclock(Math.max(1, recipe.mEUt), Math.max(1, recipe.mDuration))
                    .setDurationModifier(1.25);
            }

            @Override
            public void drawEnergyInfo(RecipeDisplayInfo info) {
                long litres = info.calculator.getConsumption();
                info.drawText(
                    translateToLocalFormatted(
                        "GT5U.nei.display.total.steam",
                        formatNumber(litres * info.calculator.getDuration())));
                info.drawText(translateToLocalFormatted("GT5U.nei.display.usage.steam", formatNumber(litres * 20)));
            }
        };
    }

    @Override
    public IStructureDefinition<MTSteamMachine> getStructureDefinition() {
        return STRUCTURES.computeIfAbsent(type, MTSteamMachine::createStructure);
    }

    private static IStructureDefinition<MTSteamMachine> createStructure(MTSteamMachineType type) {
        return StructureDefinition.<MTSteamMachine>builder()
            .addShape(MAIN, type.shape)
            .addElement(
                'C',
                ofChain(
                    buildHatchAdder(MTSteamMachine.class).adder(MTSteamMachine::addSteamInputFluidHatch)
                        .hatchIds(
                            31040,
                            MTSteamRegistration.LARGE_INPUT_ID,
                            MTSteamRegistration.HUGE_INPUT_ID,
                            MTSteamRegistration.DOWNLOAD_ID)
                        // Only the automatic builder stops at one. Manual checks accept every installed steam hatch.
                        .shouldReject(MTSteamMachine::hasSteamSupply)
                        .casingIndex(bronzeCasing.textureId)
                        .hint(1)
                        .build(),
                    buildHatchAdder(MTSteamMachine.class)
                        .atLeast(
                            SteamHatchElement.InputBus_Steam,
                            SteamHatchElement.OutputBus_Steam,
                            InputBus,
                            OutputBus,
                            InputHatch,
                            OutputHatch)
                        .casingIndex(bronzeCasing.textureId)
                        .hint(1)
                        .buildAndChain(),
                    tiered(sBlockCasings1, 10, sBlockCasings2, 0)))
            .addElement(
                'F',
                tiered(sBlockFrames, Materials.Bronze.mMetaItemSubID, sBlockFrames, Materials.Steel.mMetaItemSubID))
            .addElement('G', tiered(sBlockCasings2, 2, sBlockCasings2, 3))
            .addElement('P', tiered(sBlockCasings2, 12, sBlockCasings2, 13))
            .addElement('H', tiered(sBlockCasings3, 13, sBlockCasings3, 14))
            .addElement('M', tiered(Blocks.iron_block, 0, sBlockMetal6, 13))
            .addElement('V', chainAllGlasses())
            .addElement('W', ofAnyWater(false))
            .build();
    }

    /** All tiered elements write the same field. Even a shell made entirely of hatches has a definite tier. */
    private static IStructureElement<MTSteamMachine> tiered(Block bronze, int bronzeMeta, Block steel, int steelMeta) {
        return ofBlocksTiered((block, meta) -> {
            if (block == bronze && meta == bronzeMeta) return 1;
            if (block == steel && meta == steelMeta) return 2;
            return null;
        },
            Arrays.asList(Pair.of(bronze, bronzeMeta), Pair.of(steel, steelMeta)),
            0,
            (machine, tier) -> machine.structureTier = tier,
            machine -> machine.structureTier);
    }

    @Override
    public void construct(ItemStack trigger, boolean hintsOnly) {
        buildPiece(MAIN, trigger, hintsOnly, type.width / 2, type.height - 2, 0);
    }

    @Override
    public int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment environment) {
        if (mMachine) return -1;
        return survivalBuildPiece(MAIN, trigger, type.width / 2, type.height - 2, 0, budget, environment, false, true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        structureTier = 0;
        recipeTier = 1;
        if (!checkPiece(MAIN, type.width / 2, type.height - 2, 0, errors)) return;
        if (structureTier == 0) {
            errors.add(StructureErrorRegistry.UNKNOWN_TIER);
            return;
        }
        updateHatchTexture();
        if (!hasSteamSupply()) checkHasSteamInput(errors);
        if (mSteamInputs.isEmpty() && mInputBusses.isEmpty()
            && mInputHatches.stream()
                .allMatch(MTSteamWirelessDownloadHatch.class::isInstance)
            && mDualInputHatches.isEmpty()) {
            errors.add(StructureErrors.of("messtech.steam.structure.missingInput"));
        }
        if (mSteamOutputs.isEmpty() && mOutputBusses.isEmpty() && mOutputHatches.isEmpty()) {
            errors.add(StructureErrors.of("messtech.steam.structure.missingOutput"));
        }
        for (MTEHatch hatch : steamSupplies()) {
            if (hatch instanceof MTHugeSteamInputHatch || hatch instanceof MTSteamWirelessDownloadHatch) recipeTier = 3;
            else if (hatch instanceof MTLargeSteamInputHatch) recipeTier = Math.max(recipeTier, 2);
        }
        recipeTier = Math.min(type.maxTier, recipeTier);
    }

    @Override
    public boolean onRunningTick(ItemStack stack) {
        pendingItemOutput = null;
        if (mProgresstime < mMaxProgresstime - 1 || mOutputItems == null
            || mOutputItems.length == 0
            || !protectsExcessItem()) return super.onRunningTick(stack);

        // GT clears mOutputItems even after a partial ejection. Keep the batch on its last tick until it fits.
        ItemEjectionHelper output = MTSteamItemOutput.prepare(getOutputBusses(), mOutputItems);
        if (output == null) {
            checkRecipeResult = CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
            return false;
        }
        if (checkRecipeResult == CheckRecipeResultRegistry.ITEM_OUTPUT_FULL) {
            checkRecipeResult = CheckRecipeResultRegistry.SUCCESSFUL;
        }
        if (!super.onRunningTick(stack)) return false;
        pendingItemOutput = output;
        return true;
    }

    @Override
    public boolean addItemOutputs(@NotNull ItemStack[] items) {
        // runMachine calls this in the same tick, after charging steam. Commit exactly the checked transaction.
        if (pendingItemOutput == null || items != mOutputItems) return super.addItemOutputs(items);
        ItemEjectionHelper output = pendingItemOutput;
        pendingItemOutput = null;
        output.commit();
        return true;
    }

    private double recipeDuration(GTRecipe recipe) {
        return Math.max(1, recipe.mDuration) * (isHighPressure() ? 0.625 : 1.25) / (1 << getSteamOverclock());
    }

    private double steamMultiplier(GTRecipe recipe) {
        // For a sub-tick recipe each parallel only occupies a fraction of a tick.
        return (isHighPressure() ? 2 : 1) * (1 << (2 * getSteamOverclock())) * Math.min(1, recipeDuration(recipe));
    }

    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new ProcessingLogic() {

            @Override
            protected @Nonnull CheckRecipeResult validateRecipe(@Nonnull GTRecipe recipe) {
                if (recipe.mEUt > availableVoltage) return CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt);
                if (recipeDuration(recipe) >= Integer.MAX_VALUE) return CheckRecipeResultRegistry.DURATION_OVERFLOW;
                if (recipe.getMetadataOrDefault(COMPRESSION_TIER, 0) > 0) {
                    return SimpleCheckRecipeResult.ofFailure("messtech_steam_compression");
                }
                if (GTMod.proxy.mLowGravProcessing
                    && (recipe.mSpecialValue == -100 || recipe.mSpecialValue == -300
                        || recipe.getMetadataOrDefault(LOW_GRAVITY, false))
                    && !MTEBasicMachine
                        .isValidForLowGravity(recipe, getBaseMetaTileEntity().getWorld().provider.dimensionId)) {
                    return SimpleCheckRecipeResult.ofFailure("messtech_steam_gravity");
                }
                if (recipe.mSpecialValue == -200 || recipe.mSpecialValue == -300
                    || recipe.getMetadataOrDefault(CLEANROOM, false)) {
                    ICleanroom room = cleanroomReference.getCleanroom();
                    if (room == null || !room.isValidCleanroom() || room.getCleanness() <= 0) {
                        return SimpleCheckRecipeResult.ofFailure("messtech_steam_cleanroom");
                    }
                }
                if (getSteamStoredLitres() < Math.ceil(Math.max(1, recipe.mEUt) * steamMultiplier(recipe))) {
                    return SimpleCheckRecipeResult.ofFailure("messtech_insufficient_steam");
                }
                return CheckRecipeResultRegistry.SUCCESSFUL;
            }

            @Override
            protected @Nonnull ParallelHelper createParallelHelper(@Nonnull GTRecipe recipe) {
                // Voltage limits the recipe, while the contents of the steam hatches limit the work per tick.
                double duration = recipeDuration(recipe);
                int throughput = (int) (maxParallel / Math.min(1, duration));
                double cost = Math.max(1, recipe.mEUt) * steamMultiplier(recipe);
                int feasible = (int) Math.min(throughput, getSteamStoredLitres() / cost);
                return super.createParallelHelper(recipe).setMaxParallel(feasible)
                    .setAvailableEUt(Long.MAX_VALUE);
            }

            @Override
            protected @Nonnull OverclockCalculator createOverclockCalculator(@Nonnull GTRecipe recipe) {
                return OverclockCalculator.ofNoOverclock(Math.max(1, recipe.mEUt), Math.max(1, recipe.mDuration))
                    .setEUt(availableVoltage)
                    .setMaxTierSkips(0)
                    .setDurationUnderOneTickSupplier(() -> Math.max(1, recipeDuration(recipe)))
                    .setEUtDiscount(steamMultiplier(recipe));
            }
        }.noRecipeCaching()
            .setMaxParallelSupplier(this::getTrueParallel);
    }
}
