package com.MessTech.common.machine;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlocksTiered;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_ASSEMBLY_LINE_GLOW;
import static gregtech.api.util.GTStructureUtility.buildHatchAdder;
import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.apache.commons.lang3.tuple.Pair;

import com.MessTech.common.machine.Base.MTModuleHatchElement;
import com.MessTech.common.machine.Base.MTModuleMultiMachineBase;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.ICasingTextureProvider;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.common.misc.GTStructureChannels;
import tectech.thing.metaTileEntity.hatch.MTEHatchEnergyMulti;

public class MTBabyAssembler extends MTModuleMultiMachineBase<MTBabyAssembler> implements ICasingTextureProvider {

    private static final String STRUCTURE_PIECE_MAIN = "main";
    private static final int HORIZONTAL_OFFSET = 1;
    private static final int VERTICAL_OFFSET = 1;
    private static final int DEPTH_OFFSET = 0;
    private static final Casings CASING = Casings.SolidSteelMachineCasing;

    // spotless:off
    private static final String[][] STRUCTURE = {
        {"AAAA  ", "AAAA  ", "AAAA  "},
        {"A~AA  ", "A BBBB", "AAAA  "},
        {"AAAAAA", "AAAAAA", "AAAAAA"}
    };
    // spotless:on

    private static final IStructureDefinition<MTBabyAssembler> STRUCTURE_DEFINITION = StructureDefinition
        .<MTBabyAssembler>builder()
        .addShape(STRUCTURE_PIECE_MAIN, transpose(STRUCTURE))
        .addElement(
            'A',
            buildHatchAdder(MTBabyAssembler.class)
                .atLeast(
                    HatchElement.InputBus,
                    HatchElement.OutputBus,
                    HatchElement.InputHatch,
                    HatchElement.Energy.or(HatchElement.MultiAmpEnergy),
                    MTModuleHatchElement.Module)
                .casingIndex(CASING.getTextureId())
                .hint(1)
                .buildAndChain(CASING.asElement()))
        .addElement(
            'B',
            GTStructureChannels.PIPE_CASING.use(
                ofBlocksTiered(
                    MTBabyAssembler::getPipeTierFromMeta,
                    List.of(
                        Pair.of(GregTechAPI.sBlockCasings2, 12),
                        Pair.of(GregTechAPI.sBlockCasings2, 13),
                        Pair.of(GregTechAPI.sBlockCasings2, 14),
                        Pair.of(GregTechAPI.sBlockCasings2, 15)),
                    -1,
                    (machine, tier) -> machine.pipeTier = tier,
                    machine -> machine.pipeTier)))
        .build();

    private int pipeTier = -1;

    public MTBabyAssembler(int id, String name, String regionalName) {
        super(id, name, regionalName);
    }

    public MTBabyAssembler(String name) {
        super(name);
    }

    private static Integer getPipeTierFromMeta(Block block, int meta) {
        return block == GregTechAPI.sBlockCasings2 && meta >= 12 && meta <= 15 ? meta - 11 : null;
    }

    @Override
    public IStructureDefinition<MTBabyAssembler> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    protected void checkMachineStructure(IGregTechTileEntity baseTile, ItemStack stack, List<StructureError> errors) {
        pipeTier = -1;
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, errors)) return;
        checkHasInputBus(errors);
        checkHasOutputBus(errors);
        checkHasAnyEnergy(errors);
    }

    @Override
    public boolean addMultiAmpEnergyInputToMachineList(IGregTechTileEntity tileEntity, int casingIndex) {
        return tileEntity != null && tileEntity.getMetaTileEntity() instanceof MTEHatchEnergyMulti hatch
            && hatch.getAmperes() <= 64
            && super.addMultiAmpEnergyInputToMachineList(tileEntity, casingIndex);
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFFSET,
            VERTICAL_OFFSET,
            DEPTH_OFFSET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        return RecipeMaps.assemblerRecipes;
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return false;
    }

    @Override
    protected float getBaseSpeedBonus() {
        return (float) (Math.pow(0.75, Math.max(0, pipeTier)) / 3);
    }

    @Override
    protected float getBaseEuModifier() {
        return 0.85F;
    }

    private static final int RECIPE_TIER_BONUS = 2;

    private long getHatchVoltage() {
        return GTValues.V[(int) getEnergyHatchTier()];
    }

    @Override
    protected void setProcessingLogicPower(ProcessingLogic logic) {
        long voltage = getHatchVoltage();
        // Mixed hatch tiers supply only as many full amps at this voltage as their total EU/t can cover.
        logic.setAvailableVoltage(voltage);
        boolean singleStandardHatch = mEnergyHatches.size() == 1 && mExoticEnergyHatches.isEmpty();
        logic.setAvailableAmperage(singleStandardHatch ? 1 : getMaxInputEu() / voltage);
        logic.setMaxTierSkips(RECIPE_TIER_BONUS);
        logic.setAmperageOC(true);
    }

    @Override
    protected CheckRecipeResult validateProcessingRecipe(GTRecipe recipe) {
        int limit = Math.min(GTValues.V.length - 1, (int) getEnergyHatchTier() + RECIPE_TIER_BONUS);
        return recipe.mEUt > GTValues.V[limit] ? CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt)
            : CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity tileEntity) {
        return new MTBabyAssembler(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GTCEU_LOOP_ASSEMBLER;
    }

    @Override
    public ITexture getCasingTexture() {
        return CASING.getCasingTexture();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity baseTile, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean active, boolean redstone) {
        return Textures.BlockIcons.createTextureWithCasing(
            this,
            side,
            facing,
            active,
            OVERLAY_FRONT_ASSEMBLY_LINE,
            OVERLAY_FRONT_ASSEMBLY_LINE_GLOW,
            OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE,
            OVERLAY_FRONT_ASSEMBLY_LINE_ACTIVE_GLOW);
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        String hatchInfo = translateToLocal("machine.babyassembler.tooltip.hatch_info");
        return new MultiblockTooltipBuilder().addMachineType(translateToLocal("machine.babyassembler.machinetype"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.desc"))
            .addSeparator()
            .addInfo(translateToLocal("machine.babyassembler.tooltip.bonus.header"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.bonus.speed"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.bonus.eu"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.bonus.pipe"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.bonus.overclock"))
            .addSeparator()
            .addInfo(translateToLocal("machine.babyassembler.tooltip.structure.header"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.structure.casing"))
            .addInfo(translateToLocal("machine.babyassembler.tooltip.structure.energy"))
            .beginStructureBlock(6, 3, 3, false)
            .addController(translateToLocal("machine.babyassembler.tooltip.controller"))
            .addCasingInfoExactly(translateToLocal("machine.babyassembler.tooltip.pipe_casing"), 4, true)
            .addInputBus(hatchInfo, 1)
            .addOutputBus(hatchInfo, 1)
            .addInputHatch(hatchInfo, 1)
            .addEnergyHatch(hatchInfo, 1)
            .addOtherStructurePart(translateToLocal("machine.babyassembler.tooltip.module_hatch"), hatchInfo, 1)
            .toolTipFinisher();
    }
}
