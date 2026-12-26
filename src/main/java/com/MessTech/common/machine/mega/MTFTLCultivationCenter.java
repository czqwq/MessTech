package com.MessTech.common.machine.mega;

import static com.MessTech.common.machine.mega.MegaShape.CULTIVATION;
import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;

import javax.annotation.Nonnull;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.recipe.MTRecipeMaps;
import com.cleanroommc.modularui.drawable.UITexture;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.Mods;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.gui.modularui.GTUITextures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gtPlusPlus.xmod.gregtech.common.blocks.textures.TexturesGtBlock;

public final class MTFTLCultivationCenter extends MTMegaModeMachine<MTFTLCultivationCenter> {

    private static final int FARM = 1;
    private static final int BREEDING = 2;
    private MegaIndustrialFarm farm;

    public MTFTLCultivationCenter(int id, String name, String regionalName) {
        super(id, name, regionalName, CULTIVATION);
    }

    private MTFTLCultivationCenter(String name) {
        super(name, CULTIVATION);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTFTLCultivationCenter(mName);
    }

    private static final class Structure {

        static final IStructureDefinition<MTFTLCultivationCenter> DEFINITION = MegaStructures.cultivation();
    }

    @Override
    public IStructureDefinition<MTFTLCultivationCenter> getStructureDefinition() {
        return Structure.DEFINITION;
    }

    @Override
    public boolean supportsCraftingMEBuffer() {
        return false;
    }

    @Override
    public boolean addInputBusToMachineList(IGregTechTileEntity tile, int casing) {
        // Like GT's tree farm, never damage a stocking bus's disposable ME snapshot.
        if (tile == null || tile.getMetaTileEntity() instanceof MTEHatchInputBusME) return false;
        return super.addInputBusToMachineList(tile, casing);
    }

    @Override
    public boolean addInputHatchToMachineList(IGregTechTileEntity tile, int casing) {
        if (tile == null || tile.getMetaTileEntity() instanceof IDualInputHatch) return false;
        return super.addInputHatchToMachineList(tile, casing);
    }

    @Override
    public int totalMachineMode() {
        return 3;
    }

    @Override
    public boolean supportsBatchMode() {
        return false;
    }

    @Override
    protected ProcessingLogic createProcessingLogic() {
        // Keep the fake NEI map out of both recipe processing and hatch filters.
        return null;
    }

    @Nonnull
    @Override
    public Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        if (Mods.CropsNH.isModLoaded()) {
            return Arrays.asList(RecipeMaps.treeGrowthSimulatorFakeRecipes, MTRecipeMaps.seedBreedingRecipes);
        }
        return Collections.singletonList(RecipeMaps.treeGrowthSimulatorFakeRecipes);
    }

    @Override
    public int getMaxParallelRecipes() {
        MegaCycle cycle = MegaCycle.plants(getMaxInputEu(), Integer.MAX_VALUE);
        return cycle == null ? 1 : cycle.parallel;
    }

    @Nonnull
    @Override
    public CheckRecipeResult checkProcessing() {
        long power = getMaxInputEu();
        if (power < MegaCycle.PLANT_EUT) return CheckRecipeResultRegistry.insufficientPower(MegaCycle.PLANT_EUT);
        if (machineMode == FARM || machineMode == BREEDING) {
            if (!Mods.CropsNH.isModLoaded()) return SimpleCheckRecipeResult.ofFailure("mt_mega_cropsnh");
            if (machineMode == BREEDING) return MegaSeedBreeding.process(this, power, getTrueParallel());
            if (farm == null) farm = new MegaIndustrialFarm();
            return farm.process(this, power, getTrueParallel());
        }
        MegaTreeHarvest harvest = MegaTreeHarvest.prepare(getControllerSlot(), getStoredInputs());
        if (harvest == null) return SimpleCheckRecipeResult.ofFailure("no_sapling");
        ItemStack[] perRun = harvest.outputs();
        if (perRun.length == 0) return SimpleCheckRecipeResult.ofFailure("no_tools");

        int limit = Math.min(getTrueParallel(), MegaOutput.limit(perRun, Integer.MAX_VALUE) / harvest.saplings);
        if (limit == 0) return CheckRecipeResultRegistry.POWER_OVERFLOW;
        for (MegaCycle cycle = MegaCycle.plants(power, limit); cycle
            != null; cycle = MegaCycle.plants(power, cycle.parallel - 1)) {
            ItemStack[] outputs = MegaOutput.scale(perRun, cycle.parallel * harvest.saplings);
            if (!MegaOutput.fits(this, outputs)) continue;
            harvest.commitTools();
            return startHarvest(cycle, outputs);
        }
        return CheckRecipeResultRegistry.ITEM_OUTPUT_FULL;
    }

    CheckRecipeResult startHarvest(MegaCycle cycle, ItemStack[] items) {
        mOutputItems = items;
        mOutputFluids = null;
        lEUt = -cycle.eut;
        mMaxProgresstime = cycle.ticks;
        mEfficiency = mEfficiencyIncrease = 10000;
        updateSlots();
        return machineMode == 0 ? SimpleCheckRecipeResult.ofSuccess("growing_trees")
            : CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        if (farm != null) farm.save(tag);
    }

    @Override
    public void loadNBTData(NBTTagCompound tag) {
        super.loadNBTData(tag);
        if (Mods.CropsNH.isModLoaded()) {
            farm = new MegaIndustrialFarm();
            farm.load(tag);
        }
    }

    @Override
    public String getMachineModeName(int mode) {
        return translateToLocal("machine.ftlcultivation.mode." + mode);
    }

    @Override
    public void setMachineModeIcons() {
        machineModeIcons.clear();
        machineModeIcons.add(GTUITextures.OVERLAY_BUTTON_MACHINEMODE_LPF_METAL);
        machineModeIcons.add(GTUITextures.OVERLAY_BUTTON_MACHINEMODE_WASHPLANT);
        machineModeIcons.add(GTUITextures.OVERLAY_BUTTON_MACHINEMODE_CHEMBATH);
    }

    @Override
    protected UITexture[] modeIcons() {
        return new UITexture[] { GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_CUTTING,
            GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_WASHPLANT, GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_SCANNER };
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return switch (machineMode) {
            case FARM -> SoundResource.GTCEU_LOOP_PUMP;
            case BREEDING -> SoundResource.GTCEU_LOOP_REPLICATOR;
            default -> SoundResource.GTCEU_LOOP_CUT;
        };
    }

    @Override
    public ITexture getCasingTexture() {
        return Casings.SterileFarmCasing.getCasingTexture();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity tile, ForgeDirection side, ForgeDirection facing, int color,
        boolean active, boolean redstone) {
        return Textures.BlockIcons.createTextureWithCasing(
            this,
            side,
            facing,
            active,
            TexturesGtBlock.oMCATreeFarm,
            TexturesGtBlock.oMCATreeFarmGlow,
            TexturesGtBlock.oMCATreeFarmActive,
            TexturesGtBlock.oMCATreeFarmActive);
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(translateToLocal("machine.ftlcultivation.machinetype"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.desc"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.tree.header"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.tree.sample"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.tree.tools"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.tree.yield"))
            .addSeparator()
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.farm.header"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.farm.seed"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.farm.soil"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.farm.water"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.farm.growth"))
            .addSeparator()
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.breeding.header"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.breeding.improve"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.breeding.uu"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.breeding.copy"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.breeding.cost"))
            .addSeparator()
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.power.header"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.power.cycle"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.power.overclock"))
            .addSeparator()
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.details"))
            .addInfo(translateToLocal("machine.ftlcultivation.tooltip.details.hint"))
            .beginStructureBlock(CULTIVATION.width, CULTIVATION.height, CULTIVATION.depth, false)
            .addController(translateToLocal("machine.mega.structure.controller"))
            .addEnergyHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addInputBus("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addOutputBus("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addInputHatch("1+", translateToLocal("machine.mega.structure.ports"), 1)
            .addStructureInfo(translateToLocal("machine.ftlcultivation.tooltip.structure"))
            .toolTipFinisher();
        return tt;
    }
}
