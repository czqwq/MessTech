package com.MessTech.common.machine;

import static net.minecraft.util.StatCollector.translateToLocal;

import com.gtnewhorizon.structurelib.structure.IStructureDefinition;

import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.MultiblockTooltipBuilder;

/** Original controller and both original layouts, retained for existing worlds. */
public final class MTChemicalTwisterLegacy extends MTChemicalTwister {

    // spotless:off
    private static final String[][] structure_string = {
        {"        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","DDDDDDDDDDDDDDDDD","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","       B B       ","D       B       D","       B B       ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","      B A B      ","       AAA       ","D     AAAAA     D","       AAA       ","      B A B      ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"      DDDDD      ","                 ","                 ","                 ","                 ","     B  A  B     ","       ACA       ","      ACCCA      ","D    ACCACCA    D","      ACCCA      ","       ACA       ","     B  A  B     ","                 ","                 ","                 ","                 ","        D        "},
        {"      DDDDD      ","                 ","                 ","                 ","                 ","     B AAA B     ","      ACCCA      ","     ACCCCCA     ","D    ACCACCA    D","     ACCCCCA     ","      ACCCA      ","     B AAA B     ","                 ","                 ","                 ","                 ","        D        "},
        {"DDDDDDDD~DDDDDDDD","D       B       D","D       B       D","D       B       D","D     BBBBB     D","D    B AAA B    D","D   B ACACA B   D","D   BACCACCAB   D","DBBBBAAA AAABBBBD","D   BACCACCAB   D","D   B ACACA B   D","D    B AAA B    D","D     BBBBB     D","D       B       D","D       B       D","D       B       D","DDDDDDDDDDDDDDDDD"},
        {"      DDDDD      ","                 ","                 ","                 ","                 ","     B AAA B     ","      ACCCA      ","     ACCCCCA     ","D    ACCACCA    D","     ACCCCCA     ","      ACCCA      ","     B AAA B     ","                 ","                 ","                 ","                 ","        D        "},
        {"      DDDDD      ","                 ","                 ","                 ","                 ","     B     B     ","       AAA       ","      AACAA      ","D     ACACA     D","      AACAA      ","       AAA       ","     B     B     ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","      B   B      ","       AAA       ","D      AAA      D","       AAA       ","      B   B      ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","       B B       ","D       B       D","       B B       ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","D               D","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        D        "},
        {"        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","DDDDDDDDDDDDDDDDD","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        ","        D        "}
    };

    private static final String[][] structure_tier2 = {
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        F        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","       FHF       ","       HIH       ","       FHF       ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","      F H F      ","       I I       ","      H   H      ","       I I       ","      F H F      ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","     F  H  F     ","      I J I      ","       JJJ       ","     HJJJJJH     ","       JJJ       ","      I J I      ","     F  H  F     ","                 ","                 ","                 ","                 ","                 "},
        {"        H        ","                 ","                 ","                 ","    F   H   F    ","     I  J  I     ","       JGJ       ","      JGGGJ      ","H   HJGGGGGJH   H","      JGGGJ      ","       JGJ       ","     I  J  I     ","    F   H   F    ","                 ","                 ","                 ","        H        "},
        {"       HHH       ","                 ","                 ","   F    H    F   ","    I       I    ","       JJJ       ","      JGGGJ      ","H    JGGGGGJ    H","H  H JGGGGGJ H  H","H    JGGGGGJ    H","      JGGGJ      ","       JJJ       ","    I       I    ","   F    H    F   ","                 ","                 ","       HHH       "},
        {"     FHH~HHF     ","    F   H   F    ","   F    H    F   ","  FI   H H   IF  "," F    H   H    F ","F    H JJJ H    F","H   H JGGGJ H   H","H  H JGGGGGJ H  H","HHH  JGGGGGJ  HHH","H  H JGGGGGJ H  H","H   H JGGGJ H   H","F    H JJJ H    F"," F    H   H    F ","  FI   H H   IF  ","   F    H    F   ","    F   H   F    ","     FHHHHHF     "},
        {"       HHH       ","                 ","                 ","   F    H    F   ","    I       I    ","       JJJ       ","      JGGGJ      ","H    JGGGGGJ    H","H  H JGGGGGJ H  H","H    JGGGGGJ    H","      JGGGJ      ","       JJJ       ","    I       I    ","   F    H    F   ","                 ","                 ","       HHH       "},
        {"        H        ","                 ","                 ","                 ","    F   H   F    ","     I     I     ","       JJJ       ","      JJGJJ      ","H   H JGGGJ H   H","      JJGJJ      ","       JJJ       ","     I     I     ","    F   H   F    ","                 ","                 ","                 ","        H        "},
        {"                 ","                 ","                 ","                 ","                 ","     F  H  F     ","      I   I      ","       JJJ       ","     H JJJ H     ","       JJJ       ","      I   I      ","     F  H  F     ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","      F H F      ","       I I       ","      H   H      ","       I I       ","      F H F      ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","       FHF       ","       HIH       ","       FHF       ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","        F        ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "},
        {"                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 ","                 "}
    };
    // spotless:on

    private static final IStructureDefinition<MTChemicalTwister> STRUCTURE_DEFINITION = createStructureDefinition(
        structure_string,
        structure_tier2);

    public MTChemicalTwisterLegacy(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    private MTChemicalTwisterLegacy(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTChemicalTwisterLegacy(mName);
    }

    @Override
    public IStructureDefinition<MTChemicalTwister> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltipHeader() {
        return super.createTooltipHeader().addStructureDeprecatedLine()
            .addStructureInfo(translateToLocal("machine.chemicaltwister.structureinfo.legacy"));
    }
}
