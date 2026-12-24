package com.MessTech.common.machine;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static goodgenerator.loader.Loaders.compactFusionCoil;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE_GLOW;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_GLOW;
import static gregtech.api.util.GTRecipeBuilder.INGOTS;
import static gregtech.api.util.GTStructureUtility.activeCoils;
import static gregtech.api.util.GTStructureUtility.ofCoil;
import static gregtech.api.util.ParallelHelper.addFluidsLong;
import static gregtech.api.util.ParallelHelper.addItemsLong;
import static gregtech.api.util.ParallelHelper.calculateIntegralChancedOutputMultiplier;
import static net.minecraft.util.StatCollector.translateToLocal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.machine.Base.MTMultiMachineBase;
import com.MessTech.common.machine.Base.MTProcessingLogic;
import com.MessTech.common.recipe.MTRecipeMaps;
import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.HeatingCoilLevel;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.TAE;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.ICasingTextureProvider;
import gregtech.api.interfaces.tileentity.IGregTechDeviceInformation;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.objects.ItemData;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.common.misc.GTStructureChannels;
import gtPlusPlus.xmod.gregtech.common.blocks.textures.TexturesGtBlock;

public class MTChemicalTwister extends MTMultiMachineBase<MTChemicalTwister>
    implements ISurvivalConstructable, ICasingTextureProvider {

    private static final int HORIZONTAL_OFFSET = 8;
    private static final int VERTICAL_OFFSET = 8;
    private static final int DEPTH_OFFSET = 0;

    // region Controller textures
    /**
     * Face of the level 2 (概率毁灭者) controller = GT++ QFT's own four icon containers (what
     * {@code MTEQuantumForceTransformer#getTexture} passes to {@link Textures.BlockIcons#createTextureWithCasing}).
     * <p>
     * Fields, not lazy reads: a {@code TexturesGtBlock.CustomIcon} registers with
     * {@code GregTechAPI.sGTBlockIconload} in its constructor and GT walks that list only while loading textures, so a
     * first-frame read would render an empty face.
     */
    private static final IIconContainer QFT_FACE = TexturesGtBlock.oMCAQFT;
    private static final IIconContainer QFT_FACE_GLOW = TexturesGtBlock.oMCAQFTGlow;
    private static final IIconContainer QFT_FACE_ACTIVE = TexturesGtBlock.oMCAQFTActive;
    private static final IIconContainer QFT_FACE_ACTIVE_GLOW = TexturesGtBlock.oMCAQFTActiveGlow;

    /**
     * Casing of the level 2 controller (element {@code F}): the QFT shell's BulkProductionFrame (GT++
     * {@code blockCasings2Misc:12}), copied as a block because its GT casing id {@code TAE.getIndexFromPage(1, 12)} is
     * an unregistered slot (the block skips meta 12) - what {@code TextureFactory.of} does for any casing-index-less
     * block.
     */
    private static final ITexture TIER2_CASING = TextureFactory
        .of(Casings.BulkProductionFrame.getBlock(), Casings.BulkProductionFrame.getBlockMeta());
    // endregion

    // region Structure definition
    protected static final String STRUCTURE_PIECE_MAIN = "main";
    /** The level 2 (概率毁灭者) piece; its hatches sit on the SpaceTimeContinuumRipper. */
    protected static final String STRUCTURE_PIECE_TIER2 = "tier2";

    // Double helix towers. Layers run from top to bottom, with the controller at (8, 8, 0) after transpose.
    // The preview highlights 20 convenient hatch locations. All D and H casings accept hatches.
    // spotless:off
    private static final String[][] structure_string = {
        {"                 ","                 ","       DDD       ","      AAAAA      ","     BAAAAAB     ","    BB DDD BB    ","   AA       AA   ","  DAAD     DAAD  ","  DAAD     DAAD  ","  DAAD     DAAD  ","   AA       AA   ","    BB DDD BB    ","     BAAAAAB     ","      AAAAA      ","       DDD       ","                 ","                 "},
        {"                 ","       ABA       ","   D AAAAAAA     ","   BAADABADADBD  ","   DAD ABA DAA   ","  AAD  ABA  DAA  ","  AD  DCCCD  DA  "," AAAAAC   CAAAAA "," BABBBC   CBBBAB "," AAAAAC   CAAAAA ","  AD  DCCCD  DA  ","  AAD  ABA  DAA  ","   AAD ABA DAD   ","  DBDADABADAAB   ","     AAAAAAA D   ","       ABA       ","                 "},
        {"                 ","       DDD       ","   D  DDBDD      ","   BDDAABAACDBD  ","   DAA  B  CCD   ","   DA       CC   ","  DA   AAA   CC  "," DDA  ACCCA  CCD "," DBBB AC CA BBBD "," DCC  ACCCA  ADD ","  CC   AAA   AD  ","   CC       AD   ","   DCC  B  AAD   ","  DBDCAABAADDB   ","      DDBDD  D   ","       DDD       ","                 "},
        {"                 ","                 ","         CC      ","         CCC     ","           CC    ","            CC   ","                 ","       AAA       ","       A A       ","       AAA       ","                 ","   CC            ","    CC           ","     CCC         ","      CC         ","                 ","                 "},
        {"                 ","                 ","       CCCC      ","       CCCCC     ","                 ","                 ","                 ","       CCC       ","       C C       ","       CCC       ","                 ","                 ","                 ","     CCCCC       ","      CCCC       ","                 ","                 "},
        {"                 ","                 ","      CCCC       ","     CCCCC       ","     C           ","                 ","                 ","       DDD       ","       D D       ","       DDD       ","                 ","                 ","           C     ","       CCCCC     ","       CCCC      ","                 ","                 "},
        {"                 ","                 ","      CC         ","     CCC         ","    CC           ","   CC            ","        A        ","       AAA       ","      AA AA      ","       AAA       ","        A        ","            CC   ","           CC    ","         CCC     ","         CC      ","                 ","                 "},
        {"       DDD       ","       AAA       ","                 ","     C           ","    CC           ","   CC            ","  CC   BBB       ","  CC  BCCCB      ","      BC CB      ","      BCCCB  CC  ","       BBB   CC  ","            CC   ","           CC    ","           C     ","                 ","                 ","                 "},
        {"      AD~DA      ","      AAAAA      ","       DBD       ","       DBD       ","       DBD       ","   C   DBD       ","  CC   DDD       ","  CC  DCCCD  CC  ","  CC  DC CD  CC  ","  CC  DCCCD  CC  ","       DDD   CC  ","             C   ","                 ","                 ","                 ","                 ","                 "},
        {"       DDD       ","       AAA       ","                 ","                 ","                 ","            CC   ","       BBB   CC  ","  CC  BCCCB  CC  ","  CC  BC CB  CC  ","  CC  BCCCB  CC  ","  CC   BBB       ","   CC            ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","           C     ","           CC    ","            CC   ","        A    CC  ","       AAA   CC  ","      AA AA      ","  CC   AAA       ","  CC    A        ","   CC            ","    CC           ","     C           ","                 ","                 ","                 "},
        {"                 ","                 ","         CC      ","         CCC     ","           CC    ","            CC   ","                 ","       DDD       ","       D D       ","       DDD       ","                 ","   CC            ","    CC           ","     CCC         ","      CC         ","                 ","                 "},
        {"                 ","                 ","       CCCC      ","       CCCCC     ","                 ","                 ","                 ","       CCC       ","       C C       ","       CCC       ","                 ","                 ","                 ","     CCCCC       ","      CCCC       ","                 ","                 "},
        {"                 ","       ABA       ","      CCCC       ","     CCCCC       ","     C           ","                 ","                 "," A     AAA     A "," B     A A     B "," A     AAA     A ","                 ","                 ","           C     ","       CCCCC     ","       CCCC      ","       ABA       ","                 "},
        {"       DDD       ","       AAA       ","   D  CCBDD      ","   BDCCCBAADDBD  ","   DCC  B  ADD   ","   CC       AD   ","  DA   AAA   AD  ","DADA  ACCCA  ADAD","DABBB AC CA BBBAD","DADA  ACCCA  ADAD","  DA   AAA   AD  ","   DA       CC   ","   DDA  B  CCD   ","  DBDDAABCCCDB   ","      DDBCC  D   ","       AAA       ","       DDD       "},
        {"       DDD       ","     AAAAAAA     ","   DAADDDDDAA    ","   BDDDABADDDBD  ","  ADDD ABA DDDA  "," AADD  ABA  DDAA "," ADD  DCCCD  DDA ","DADAAAC   CAAADAD","DADBBBC   CBBBDAD","DADAAAC   CAAADAD"," ADD  DCCCD  DDA "," AADD  ABA  DDAA ","  ADDD ABA DDDA  ","  DBDDDABADDDB   ","    AADDDDDAAD   ","     AAAAAAA     ","       DDD       "},
        {"       DDD       ","       DDD       ","       DDD       ","   DD  DDD  DD   ","   DDD     DDD   ","    D  DDD  D    ","                 ","DDDD D     D DDDD","DDDD D     D DDDD","DDDD D     D DDDD","                 ","    D  DDD  D    ","   DDD     DDD   ","   DD  DDD  DD   ","       DDD       ","       DDD       ","       DDD       "}
    };

    private static final String[][] structure_tier2 = {
        {"                 ","                 ","       FFF       ","      FGGGF      ","     IFFFFFI     ","    II III II    ","   FF       FF   ","  FGFI     IFGF  ","  FGFI     IFGF  ","  FGFI     IFGF  ","   FF       FF   ","    II III II    ","     IFFFFFI     ","      FGGGF      ","       FFF       ","                 ","                 "},
        {"                 ","       FIF       ","   F FFFFFFF     ","   IFFFFJFFFFIF  ","   FFF FJF FFF   ","  FFF  FJF  FFF  ","  FF  FGGGF  FF  "," FFFFFG   GFFFFF "," IFJJJG   GJJJFI "," FFFFFG   GFFFFF ","  FF  FGGGF  FF  ","  FFF  FJF  FFF  ","   FFF FJF FFF   ","  FIFFFFJFFFFI   ","     FFFFFFF F   ","       FIF       ","                 "},
        {"                 ","       FFF       ","   F  GFIFG      ","   IGGFFIFFGFIF  ","   FGF  I  GGG   ","   GF       GG   ","  GF   FFF   GG  "," FFF  FGGGF  GGF "," FIII FG GF IIIF "," FGG  FGGGF  FFF ","  GG   FFF   FG  ","   GG       FG   ","   GGG  I  FGF   ","  FIFGFFIFFGGI   ","      GFIFG  F   ","       FFF       ","                 "},
        {"                 ","                 ","         GG      ","   I     GGG I   ","           GG    ","            GG   ","        J        ","       FFF       ","      JF FJ      ","       FFF       ","        J        ","   GG            ","    GG           ","   I GGG     I   ","      GG         ","                 ","                 "},
        {"                 ","                 ","       GGGG      ","   F   GGGGG F   ","                 ","                 ","        J        ","       GGG       ","      JG GJ      ","       GGG       ","        J        ","                 ","                 ","   F GGGGG   F   ","      GGGG       ","                 ","                 "},
        {"                 ","                 ","      GGGG       ","   J GGGGG   J   ","     G           ","                 ","        J        ","       FFF       ","      JF FJ      ","       FFF       ","        J        ","                 ","           G     ","   J   GGGGG J   ","       GGGG      ","                 ","                 "},
        {"                 ","                 ","      GG         ","   J GGG     J   ","    GG           ","   GG            ","        I        ","       FFF       ","      IF FI      ","       FFF       ","        I        ","            GG   ","           GG    ","   J     GGG J   ","         GG      ","                 ","                 "},
        {"       HHH       ","       FFF       ","                 ","   J G       J   ","    GG           ","   GG            ","  GG   JJJ       ","  GG  JGGGJ      ","      JG GJ      ","      JGGGJ  GG  ","       JJJ   GG  ","            GG   ","           GG    ","   J       G J   ","                 ","                 ","                 "},
        {"      FH~HF      ","      FFFFF      ","       FIF       ","   J   FIF   J   ","       FIF       ","   G   FIF       ","  GG   JJJ       ","  GG  JGGGJ  GG  ","  GG  JG GJ  GG  ","  GG  JGGGJ  GG  ","       JJJ   GG  ","             G   ","                 ","   J         J   ","                 ","                 ","                 "},
        {"       HHH       ","       FFF       ","                 ","   J         J   ","                 ","            GG   ","       JJJ   GG  ","  GG  JGGGJ  GG  ","  GG  JG GJ  GG  ","  GG  JGGGJ  GG  ","  GG   JJJ       ","   GG            ","                 ","   J         J   ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","   J       G J   ","           GG    ","            GG   ","        I    GG  ","       FFF   GG  ","      IF FI      ","  GG   FFF       ","  GG    I        ","   GG            ","    GG           ","   J G       J   ","                 ","                 ","                 "},
        {"                 ","                 ","         GG      ","   J     GGG J   ","           GG    ","            GG   ","        J        ","       FFF       ","      JF FJ      ","       FFF       ","        J        ","   GG            ","    GG           ","   J GGG     J   ","      GG         ","                 ","                 "},
        {"                 ","                 ","       GGGG      ","   F   GGGGG F   ","                 ","                 ","        J        ","       GGG       ","      JG GJ      ","       GGG       ","        J        ","                 ","                 ","   F GGGGG   F   ","      GGGG       ","                 ","                 "},
        {"                 ","       FIF       ","      GGGG       ","   I GGGGG   I   ","     G           ","                 ","        J        "," F     FFF     F "," I    JF FJ    I "," F     FFF     F ","        J        ","                 ","           G     ","   I   GGGGG I   ","       GGGG      ","       FIF       ","                 "},
        {"       FFF       ","       GGG       ","   F  GGIFG      ","   IGGGGIFFGFIF  ","   FGG  I  FGG   ","   GG       FG   ","  GF   FFF   FG  ","FGFF  FGGGF  FFGF","FGIII FG GF IIIGF","FGFF  FGGGF  FFGF","  GF   FFF   FG  ","   GF       GG   ","   GGF  I  GGF   ","  FIFGFFIGGGGI   ","      GFIGG  F   ","       GGG       ","       FFF       "},
        {"       HHH       ","     FFFFFFF     ","   FFFFFFFFFF    ","   IFFFFJFFFFIF  ","  FFFF FJF FFFF  "," FFFF  FJF  FFFF "," FFF  FGGGF  FFF ","HFFFFFG   GFFFFFH","HFFJJJG   GJJJFFH","HFFFFFG   GFFFFFH"," FFF  FGGGF  FFF "," FFFF  FJF  FFFF ","  FFFF FJF FFFF  ","  FIFFFFJFFFFI   ","    FFFFFFFFFF   ","     FFFFFFF     ","       HHH       "},
        {"       FFF       ","       FFF       ","       FFF       ","   FF  FFF  FF   ","   FFF     FFF   ","    F  III  F    ","                 ","FFFF I     I FFFF","FFFF I     I FFFF","FFFF I     I FFFF","                 ","    F  III  F    ","   FFF     FFF   ","   FF  FFF  FF   ","       FFF       ","       FFF       ","       FFF       "}
    };
    // spotless:on

    private static final IStructureDefinition<MTChemicalTwister> STRUCTURE_DEFINITION = createStructureDefinition(
        structure_string,
        structure_tier2);

    static IStructureDefinition<MTChemicalTwister> createStructureDefinition(String[][] tier1, String[][] tier2) {
        return StructureDefinition.<MTChemicalTwister>builder()
            .addShape(STRUCTURE_PIECE_MAIN, transpose(tier1))
            .addElement(
                'D',
                HatchElementBuilder.<MTChemicalTwister>builder()
                    .atLeast(
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy))
                    .casingIndex(Casings.ChemicallyInertMachineCasing.textureId)
                    .hint(1)
                    .buildAndChain(
                        ofBlock(
                            Casings.ChemicallyInertMachineCasing.getBlock(),
                            Casings.ChemicallyInertMachineCasing.getBlockMeta())))
            .addElement('A', Casings.ContainmentFieldMachineCasing.asElement())
            .addElement('B', ofBlock(compactFusionCoil, 3))
            .addElement(
                'C',
                GTStructureChannels.HEATING_COIL
                    .use(activeCoils(ofCoil(MTChemicalTwister::setCoilLevel, MTChemicalTwister::getCoilLevel))))
            // Each definition has one element map for both tiers. F-J are exclusive to tier 2.
            .addShape(STRUCTURE_PIECE_TIER2, transpose(tier2))
            .addElement('F', Casings.BulkProductionFrame.asElement())
            .addElement('G', Casings.QuantumForceTransformerCoilCasing.asElement())
            .addElement(
                'H',
                HatchElementBuilder.<MTChemicalTwister>builder()
                    .atLeast(
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch,
                        HatchElement.Energy.or(HatchElement.ExoticEnergy))
                    // The ripper has no GT casing texture page (Casings#textureId is -1) and
                    // HatchElementBuilder#casingIndex rejects <= 0 - that crashed the game during class init. GT++'s
                    // own
                    // QFT uses TAE.getIndexFromPage(0, 10) for this casing's hatches, so we match it.
                    .casingIndex(TAE.getIndexFromPage(0, 10))
                    .hint(1)
                    .buildAndChain(
                        ofBlock(
                            Casings.SpaceTimeContinuumRipper.getBlock(),
                            Casings.SpaceTimeContinuumRipper.getBlockMeta())))
            .addElement('I', Casings.SpaceTimeBendingCore.asElement())
            .addElement('J', Casings.ForceFieldGlass.asElement())
            .build();
    }
    // endregion

    // region Coil / heat
    /**
     * Level of the heating coil ring (element {@code C}); {@link HeatingCoilLevel#None} = no coil (or a rejected one).
     */
    private HeatingCoilLevel mCoilLevel = HeatingCoilLevel.None;

    /**
     * Heat the controller works with: coil ring heat plus the energy tier bonus (the EBF formula), see
     * {@link #checkMachine}.
     */
    private int mHeatingCapacity;

    /** @return the level of the coil ring, {@link HeatingCoilLevel#None} when none was found. */
    public HeatingCoilLevel getCoilLevel() {
        return mCoilLevel;
    }

    /**
     * Called by structure element {@code C} once per coil block ({@code GTStructureUtility.ofCoil}); a level differing
     * from the first one fails the structure check.
     */
    public void setCoilLevel(HeatingCoilLevel aCoilLevel) {
        mCoilLevel = aCoilLevel;
    }

    /**
     * @return the heat of the coil ring itself, i.e. the value a heat recipe asks for in its {@code mSpecialValue}.
     */
    public int getCoilHeat() {
        return (int) getCoilLevel().getHeat();
    }

    /**
     * @return the heat the recipes are checked against, i.e. {@link #getCoilHeat()} plus the tier bonus; zero while
     *         the structure is not formed, see {@link #checkMachine}.
     */
    public int getHeatingCapacity() {
        return mHeatingCapacity;
    }
    // endregion

    // region Structure level
    /**
     * Level of the formed structure (0 = not formed; levels 3..4 come later, see {@link #checkMachine}).
     * <p>
     * Independent gate of the coil ring: the ring gives the heat, the level decides which recipes run at all -
     * {@link MTRecipeMaps#CHEMICAL_TWISTER_STRUCTURE_LEVEL} above this gives {@code insufficientMachineTier}. It also
     * picks the controller face ({@link #getTexture}) and is synced with {@link #getUpdateData}.
     */
    private int mStructureLevel;

    /** @return the level of the formed structure (0 when the machine is not formed). */
    public int getStructureLevel() {
        return mStructureLevel;
    }
    // endregion

    public MTChemicalTwister(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTChemicalTwister(String aName) {
        super(aName);
    }

    @Override
    public IStructureDefinition<MTChemicalTwister> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        // Coil level, heat and structure level describe the structure: reset all three first, so a check that fails
        // half way cannot leave stale values behind.
        this.mHeatingCapacity = 0;
        this.mStructureLevel = 0;
        setCoilLevel(HeatingCoilLevel.None);

        // Level 2 (概率毁灭者) first, speculatively (null, not the error list - see MTEPCBFactory#checkForNewTier), so a
        // level 1 build reports only its own errors. It has no coil ring - a fixed 12601 K (Hypogen), see
        // MTRecipeMaps.QFT_PROBABILITY_DESTROYER_HEAT - so no coil is read.
        if (checkPiece(STRUCTURE_PIECE_TIER2, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, null)) {
            this.mStructureLevel = 2;
            this.mHeatingCapacity = MTRecipeMaps.QFT_PROBABILITY_DESTROYER_HEAT;
            checkHasAnyInput(errors);
            checkHasAnyOutput(errors);
            checkHasAnyEnergy(errors);
            return;
        }

        // Level 1: coil ring of element 'C' plus the energy tier bonus, the EBF formula (levels 3..4 would go the
        // same way, biggest piece first).
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, errors)) return;
        this.mStructureLevel = 1;

        if (getCoilLevel() == HeatingCoilLevel.None) {
            errors.add(StructureErrorRegistry.COIL_LEVEL_NOT_ENOUGH);
        }

        checkHasAnyInput(errors);
        checkHasAnyOutput(errors);
        checkHasAnyEnergy(errors);

        // Without an energy hatch this computes a lower value; the missing hatch is a structure error anyway.
        this.mHeatingCapacity = getCoilHeat() + 100 * (GTUtility.getTier(getMaxInputVoltage()) - 2);
    }

    /** Heat goes to every reader of device information (scanner, sensor card, metrics), like the EBF's own heat. */
    @Override
    public void getExtraInfoData(List<String> info) {
        super.getExtraInfoData(info);
        info.add(IGregTechDeviceInformation.encode("GT5U.EBF.heat.s", NumberFormatUtil.formatNumber(mHeatingCapacity)));
    }

    /**
     * Two gates, in order:
     * <ol>
     * <li><b>structure level</b>: above it, {@link MTRecipeMaps#CHEMICAL_TWISTER_STRUCTURE_LEVEL} (default
     * {@link MTRecipeMaps#DEFAULT_CHEMICAL_TWISTER_STRUCTURE_LEVEL}) gives
     * {@code CheckRecipeResultRegistry.insufficientMachineTier};</li>
     * <li><b>heat</b>: {@code mSpecialValue} above coil heat plus tier bonus gives {@code insufficientHeat}.</li>
     * </ol>
     * Heat recipes overclock like the EBF: required vs available heat gives the heat discount and the heat overclocks;
     * {@code mSpecialValue} zero keeps the standard {@link MTMultiMachineBase} overclocking.
     */
    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new MTProcessingLogic() {

            @Nonnull
            @Override
            protected CheckRecipeResult validateRecipe(@Nonnull GTRecipe recipe) {
                int requiredLevel = recipe.getMetadataOrDefault(
                    MTRecipeMaps.CHEMICAL_TWISTER_STRUCTURE_LEVEL,
                    MTRecipeMaps.DEFAULT_CHEMICAL_TWISTER_STRUCTURE_LEVEL);
                if (requiredLevel > mStructureLevel) {
                    return CheckRecipeResultRegistry.insufficientMachineTier(requiredLevel);
                }

                return recipe.mSpecialValue <= mHeatingCapacity ? CheckRecipeResultRegistry.SUCCESSFUL
                    : CheckRecipeResultRegistry.insufficientHeat(recipe.mSpecialValue);
            }

            @Nonnull
            @Override
            protected OverclockCalculator createOverclockCalculator(@Nonnull GTRecipe recipe) {
                OverclockCalculator calculator = super.createOverclockCalculator(recipe);
                if (recipe.mSpecialValue <= 0) return calculator;

                return calculator.setRecipeHeat(recipe.mSpecialValue)
                    .setMachineHeat(mHeatingCapacity)
                    .setHeatOC(true)
                    .setHeatDiscount(true);
            }

            @Nonnull
            @Override
            public CheckRecipeResult process() {
                setEuModifier(getEuModifier());
                setSpeedBonus(getSpeedBonus());
                setOverclock(isEnablePerfectOverclock() ? 4 : 2, 4);
                return super.process();
            }

            /**
             * GT++ QFT parity ({@code MTEQuantumForceTransformer#createParallelHelper}): in fluid mode an item output
             * that has a material becomes that material's fluid instead of an item, while outputs without a material
             * stay items. The hooks replace the regular output calculation of the parallel helper and use the same
             * chanced-output roll GT uses, so the conversion follows parallel and output chance like a real output.
             * Only installed for {@link MTChemicalTwister#MODE_QFT_PROBABILITY_DESTROYER} with fluid mode on; any other
             * recipe keeps the standard calculation untouched.
             */
            @NotNull
            @Override
            protected ParallelHelper createParallelHelper(@NotNull GTRecipe recipe) {
                ParallelHelper helper = super.createParallelHelper(recipe);
                if (machineMode != MODE_QFT_PROBABILITY_DESTROYER || !mFluidMode) return helper;

                ItemStack[] outputs = recipe.mOutputs == null ? new ItemStack[0] : recipe.mOutputs;
                FluidStack[] converted = new FluidStack[outputs.length];
                boolean anyConverted = false;
                for (int i = 0; i < outputs.length; i++) {
                    converted[i] = fluidOutputOf(outputs[i]);
                    anyConverted |= converted[i] != null;
                }
                if (!anyConverted) return helper;

                return helper.setCustomItemOutputCalculation(parallel -> {
                    ArrayList<ItemStack> items = new ArrayList<>();
                    for (int i = 0; i < outputs.length; i++) {
                        ItemStack output = recipe.getOutput(i);
                        if (output == null || converted[i] != null) continue;
                        long multiplier = calculateIntegralChancedOutputMultiplier(recipe.getOutputChance(i), parallel);
                        addItemsLong(items, output.copy(), (long) output.stackSize * multiplier);
                    }
                    return items.toArray(new ItemStack[0]);
                })
                    .setCustomFluidOutputCalculation(parallel -> {
                        ArrayList<FluidStack> fluids = new ArrayList<>();
                        // Converted item outputs: one ingot of molten metal (or 1000 mB of fluid) per item, times the
                        // parallel-counted multiplier and the item stack size, exactly like GT++ QFT.
                        for (int i = 0; i < converted.length; i++) {
                            if (converted[i] == null) continue;
                            long multiplier = calculateIntegralChancedOutputMultiplier(
                                recipe.getOutputChance(i),
                                parallel);
                            long amount = (long) converted[i].amount * multiplier * outputs[i].stackSize;
                            addFluidsLong(fluids, converted[i].copy(), amount);
                        }
                        // The recipe's own fluid outputs are still produced.
                        if (recipe.mFluidOutputs != null) {
                            for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
                                FluidStack output = recipe.getFluidOutput(i);
                                if (output == null) continue;
                                long multiplier = calculateIntegralChancedOutputMultiplier(
                                    recipe.getFluidOutputChance(i),
                                    parallel);
                                addFluidsLong(fluids, output.copy(), (long) output.amount * multiplier);
                            }
                        }
                        return fluids.toArray(new FluidStack[0]);
                    });
            }
        }.setMaxParallelSupplier(this::getLimitedMaxParallel);
    }

    // region Machine modes
    /**
     * Mode 0: the one-step chemical recipes of {@link MTRecipeMaps#MTChemicalTwisterRecipes} on the level 1 structure.
     */
    public static final int MODE_CHEMICAL_TWISTER = 0;
    /** Mode 1: the QFT recipes at 100% output chance on the level 2 (概率毁灭者) structure, fixed 12601 K. */
    public static final int MODE_QFT_PROBABILITY_DESTROYER = 1;
    /**
     * Mode 2: the comb processing recipes of {@link MTRecipeMaps#combProcessingRecipes} on the level 2 (蜂窝处理者)
     * structure, fixed 12601 K. The recipes are generated by {@code MTCombProcessingRecipes} from GT5U's large chemical
     * reactor comb recipes and carry the {@code MTItemList.MTCombProcessingModule} as a non-consumed input.
     */
    public static final int MODE_COMB_PROCESSOR = 2;
    /**
     * Level of the first bigger structure (概率毁灭者), and the trigger stack size at which a build hint / NEI preview
     * switches from level 1 to level 2 - GT's tier convention, see {@link #getStructurePieceForBuild}. From here on
     * the controller renders the QFT face, see {@link #getTexture}.
     */
    public static final int STRUCTURE_LEVEL_TIER2 = 2;

    @Override
    public int totalMachineMode() {
        return 3;
    }

    @Override
    public String getMachineModeName(int mode) {
        return switch (mode) {
            case MODE_QFT_PROBABILITY_DESTROYER -> StatCollector
                .translateToLocal("machine.largechemicaltwister.mode.probability_destroyer");
            case MODE_COMB_PROCESSOR -> StatCollector
                .translateToLocal("machine.largechemicaltwister.mode.comb_processor");
            default -> StatCollector.translateToLocal("machine.largechemicaltwister.mode.chemical_twister");
        };
    }

    /**
     * The cycle follows the structure: 化学扭曲 (0) -> 概率毁灭者 (1) -> 蜂窝处理者 (2) -> 化学扭曲 (0). Mode 2 only
     * runs recipes that ask for structure level 2, so a level 1 build skips it and cycles between modes 0 and 1 only -
     * there is no point in offering a mode whose recipes the current structure can never run. Both callers (screwdriver
     * and the GUI button) go through this method, so the gate holds for both; the level is synced to the client, see
     * {@link #getUpdateData()}.
     */
    @Override
    public int nextMachineMode() {
        return switch (machineMode) {
            case MODE_CHEMICAL_TWISTER -> MODE_QFT_PROBABILITY_DESTROYER;
            // 蜂窝处理者 needs the level 2 shell, otherwise wrap back to the start.
            case MODE_QFT_PROBABILITY_DESTROYER -> mStructureLevel >= STRUCTURE_LEVEL_TIER2 ? MODE_COMB_PROCESSOR
                : MODE_CHEMICAL_TWISTER;
            default -> MODE_CHEMICAL_TWISTER;
        };
    }

    /**
     * The screwdriver switches modes (the base class also offers a GUI button when {@code totalMachineMode() > 1}),
     * refused while the machine runs so the running recipe cannot change under it. When the 概率毁灭者 mode would cycle
     * to 蜂窝处理者 but the structure is not level 2, {@link #nextMachineMode()} skips it and the player is told why.
     */
    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isActive()) {
            if (aPlayer != null) {
                aPlayer.addChatMessage(
                    new ChatComponentText(
                        EnumChatFormatting.RED
                            + StatCollector.translateToLocal("machine.largechemicaltwister.cannot_switch_active")));
            }
            return;
        }
        boolean combProcessorSkipped = machineMode == MODE_QFT_PROBABILITY_DESTROYER
            && mStructureLevel < STRUCTURE_LEVEL_TIER2;
        setMachineMode(nextMachineMode());
        if (aPlayer != null) {
            if (combProcessorSkipped) {
                aPlayer.addChatMessage(
                    new ChatComponentText(
                        EnumChatFormatting.RED
                            + StatCollector.translateToLocal("machine.largechemicaltwister.mode.comb_requires_tier2")));
            }
            aPlayer.addChatMessage(
                new ChatComponentText(
                    EnumChatFormatting.AQUA + "Mode: " + getMachineModeName(machineMode) + EnumChatFormatting.RESET));
        }
    }

    /**
     * Each mode has its own pool; mode 2's recipes ask for structure level 2 via metadata, so an invalid structure
     * reports {@code insufficientMachineTier} rather than silently running the wrong recipes.
     */
    @Override
    public RecipeMap<?> getRecipeMap() {
        return switch (machineMode) {
            case MODE_QFT_PROBABILITY_DESTROYER -> MTRecipeMaps.qftProbabilityDestroyerRecipes;
            case MODE_COMB_PROCESSOR -> MTRecipeMaps.combProcessingRecipes;
            default -> MTRecipeMaps.MTChemicalTwisterRecipes;
        };
    }

    /** All pools are listed so NEI shows this machine as the catalyst for each of them. */
    @Override
    public @Nonnull Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(
            MTRecipeMaps.MTChemicalTwisterRecipes,
            MTRecipeMaps.qftProbabilityDestroyerRecipes,
            MTRecipeMaps.combProcessingRecipes);
    }
    // endregion

    // region QFT fluid mode
    /**
     * GT++ QFT parity: QFT's {@code mFluidMode} (see {@code MTEQuantumForceTransformer}) replaces the item outputs of a
     * recipe with their materials' fluids. Here the toggle is a wire cutter right-click instead of QFT's screwdriver -
     * this machine's screwdriver already cycles the machine modes - and it only takes effect in
     * {@link #MODE_QFT_PROBABILITY_DESTROYER}; the other modes keep their item outputs. Saved to NBT with the machine
     * mode, so the toggle survives a reload.
     */
    private boolean mFluidMode = false;

    /**
     * Fluid a QFT item output is replaced with in fluid mode: one ingot of the material's molten fluid (GT++ QFT uses
     * {@code INGOTS} the same way), else 1000 mB of the material's normal fluid. {@code null} means the item has no
     * material association, in which case it is still produced as an item.
     */
    @Nullable
    private static FluidStack fluidOutputOf(@Nullable ItemStack item) {
        if (item == null) return null;
        ItemData data = GTOreDictUnificator.getAssociation(item);
        Materials material = data == null || data.mMaterial == null ? null : data.mMaterial.mMaterial;
        if (material == null || material == Materials._NULL) return null;
        if (material.mStandardMoltenFluid != null) return material.getMolten(INGOTS);
        if (material.mFluid != null) return material.getFluid(1000);
        return null;
    }

    /**
     * Wire cutter toggles fluid mode. Sneaking falls through to the base class so GT's sneak + wire cutter batch mode
     * toggle keeps working.
     */
    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer aPlayer,
        float aX, float aY, float aZ, ItemStack aTool) {
        if (aPlayer != null && !aPlayer.isSneaking()) {
            mFluidMode = !mFluidMode;
            GTUtility.sendChatTrans(
                aPlayer,
                mFluidMode ? "machine.largechemicaltwister.fluid_mode.enabled"
                    : "machine.largechemicaltwister.fluid_mode.disabled");
            return true;
        }
        return super.onWireCutterRightClick(side, wrenchingSide, aPlayer, aX, aY, aZ, aTool);
    }

    /** Fluid mode is a player setting like the machine mode, so it has to survive a reload. */
    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.setBoolean("mFluidMode", mFluidMode);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        mFluidMode = aNBT.getBoolean("mFluidMode");
    }
    // endregion

    /**
     * Which piece a build hint / survival build / NEI preview shows. The trigger's stack size is GT's "structure tier"
     * switch: {@code 1} = level 1, {@code >= 2} = level 2 - which is what makes BlockRenderer6343 offer its Tier slider
     * ({@code construct()} is called with {@code stackSize = 1, 2, 3, ...} until nothing changes). An explicit tier
     * wins, else the mode decides; the NEI preview builds a fresh machine, so it starts at level 1, while the modes
     * that need the level 2 shell (概率毁灭者, 蜂窝处理者) get level 2 hints in game.
     */
    private String getStructurePieceForBuild(@Nullable ItemStack stackSize) {
        if (stackSize != null && stackSize.stackSize >= STRUCTURE_LEVEL_TIER2) return STRUCTURE_PIECE_TIER2;
        if (machineMode == MODE_QFT_PROBABILITY_DESTROYER || machineMode == MODE_COMB_PROCESSOR) {
            return STRUCTURE_PIECE_TIER2;
        }
        return STRUCTURE_PIECE_MAIN;
    }

    /**
     * Makes the controller render the structure a build hint / survival build is about to place, see
     * {@link #getStructurePieceForBuild}. A formed machine keeps its level ({@link #checkMachine}, synced on its own);
     * an unformed one matters, as BlockRenderer6343 previews it on a dummy multiblock in a world GT never ticks - the
     * build trigger is the only place the preview can learn which structure it shows.
     */
    private void updatePreviewStructureLevel(@Nullable ItemStack stackSize) {
        if (mMachine) return;
        mStructureLevel = getStructurePieceForBuild(stackSize).equals(STRUCTURE_PIECE_TIER2) ? STRUCTURE_LEVEL_TIER2
            : 1;
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        updatePreviewStructureLevel(stackSize);
        buildPiece(
            getStructurePieceForBuild(stackSize),
            stackSize,
            hintsOnly,
            HORIZONTAL_OFFSET,
            VERTICAL_OFFSET,
            DEPTH_OFFSET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        updatePreviewStructureLevel(stackSize);
        return survivalBuildPiece(
            getStructurePieceForBuild(stackSize),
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
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTChemicalTwister(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GT_MACHINES_QUANTUM_FORCE_TRANSFORMER_LOOP;
    }

    protected MultiblockTooltipBuilder createTooltipHeader() {
        return new MultiblockTooltipBuilder().addMachineType(translateToLocal("machine.chemicaltwister.machinetype"));
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        return createTooltipHeader().addInfo(translateToLocal("machine.chemicaltwister.tooltip.desc"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.header"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.switch"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.chemical"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.qft"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.comb"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.catalyst"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.modes.fluid"))
            .addInfo(translateToLocal("machine.chemicaltwister.tooltip.heat.poc"))
            .addSeparator()
            .addSubChannel(GTStructureChannels.HEATING_COIL)
            .addStructureInfo(translateToLocal("machine.chemicaltwister.structureinfo.1"))
            .toolTipFinisher();
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        // The face follows the formed structure, not the mode: level 1 = Large Chemical Reactor controller (idle or
        // running, each with its glow layer) on Chemically Inert Machine Casing, level 2 = 概率毁灭者 (QFT shell), QFT
        // face on BulkProductionFrame. GT composes both, see getCasingTexture and STRUCTURE_LEVEL_TIER2.
        if (mStructureLevel >= STRUCTURE_LEVEL_TIER2) {
            return Textures.BlockIcons.createTextureWithCasing(
                this,
                side,
                facing,
                aActive,
                QFT_FACE,
                QFT_FACE_GLOW,
                QFT_FACE_ACTIVE,
                QFT_FACE_ACTIVE_GLOW);
        }
        return Textures.BlockIcons.createTextureWithCasing(
            this,
            side,
            facing,
            aActive,
            OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR,
            OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_GLOW,
            OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE,
            OVERLAY_FRONT_LARGE_CHEMICAL_REACTOR_ACTIVE_GLOW);
    }

    /**
     * Casing of the controller, i.e. what element {@code D} (level 1) or {@code F} (level 2) is built from; see
     * {@link #getTexture}. The level is client side too, see {@link #getUpdateData}.
     */
    @Override
    public ITexture getCasingTexture() {
        if (mStructureLevel >= STRUCTURE_LEVEL_TIER2) return TIER2_CASING;
        return Casings.ChemicallyInertMachineCasing.getCasingTexture();
    }

    /**
     * The structure level decides how the controller looks (see {@link #getTexture}), so the client needs it - and
     * only a structure check can know it ({@code MTEMultiBlockBase#checkStructure} does nothing on the client). GT
     * syncs this byte in the tile data packet whenever it changes, so a loaded chunk renders right away.
     */
    @Override
    public byte getUpdateData() {
        return (byte) mStructureLevel;
    }

    /** Client side mirror of the level the last structure check found, see {@link #getUpdateData}. */
    @Override
    public void onValueUpdate(byte aValue) {
        mStructureLevel = aValue;
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return true;
    }

    @Override
    protected float getSpeedBonus() {
        return 1;
    }

    @Override
    public int getMaxParallelRecipes() {
        return 123123;
    }
}
