package com.MessTech.common.machine;

import static gregtech.api.util.GTStructureUtility.ofFrame;

import net.minecraft.util.StatCollector;

import gregtech.api.enums.Materials;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.MultiblockTooltipBuilder;

/** Original 33 x 9 x 9 reactor retained for placed machines and controller items in existing worlds. */
public final class MTReactorLegacy extends MTReactor {

    // spotless:off
    @SuppressWarnings("SpellCheckingInspection")
    private static final String[][] structure_string = new String[][]{
        {"                                 ","            HH     HH            ","          HHHHH   HHHHH          ","         HHHHHH   HHHHHH         ","         HIIIIHH HHIIIIH         ","         HHHHHH   HHHHHH         ","          HHHHH   HHHHH          ","            HH     HH            ","                                 "},
        {"            HH     HH            ","GGGGGGG   HH  H   H  HH          ","GCCCCCG  H E   H H E E HH        ","GCCCCCG H      HHH      HH       ","GCCCCCG H       H       HH       ","GCCCCCG H  E   HHH      HH       ","GCCCCCG  H E   H H E E HH        ","GGGGGGG   HH  H   H  HH          ","            HH     HH            "},
        {"          HHHHH   HHHHH          ","GKKKKKG  H E   H H E E HH        ","C     C H  E    H  E E   H       ","C I I CG     E   E E      HAAAHHI","C  D  CG                  HAAAHHI","C I I CG   E   E     E    HAAAHHI","C     C H  E    H  E E   H       ","GCCCCCG  H E   H H E E HH        ","          HHHHH   HHHHH          "},
        {"         HHHHHH   HHHHHH         ","GKKKKKG H      HHH      HH       ","C     CG   E   E     E    HAAAHHI","C DDD GF   E       E E          J","C DDD GF     E E E     E  BB BBBJ","C DDD GF   E       E E          J","C     CG     E   E E      HAAAHHI","GCCCCCG H      HHH      HH       ","         HHHHHH   HHHHHH         "},
        {"         HIIIIHH HHIIIIH         ","GKK~KKG H       H       HH       ","C     CG                  HAAAHHI","C DDD GF     E E E     E  BB BBBJ","D D D EEEEEEEEEEEEEEEEEEEEEEEEEEJ","C DDD GF     E E E     E  BB BBBJ","C     CG                  HAAAHHI","GCCCCCG H       H       HH       ","         HIIIIHH HHIIIIH         "},
        {"         HHHHHH   HHHHHH         ","GKKKKKG H      HHH      HH       ","C     CG     E   E E      HAAAHHI","C DDD GF   E       E E          J","D DDD GF     E E E     E  BB BBBJ","C DDD GF   E       E E          J","C     CG   E   E     E    HAAAHHI","GCCCCCG H      HHH      HH       ","         HHHHHH   HHHHHH         "},
        {"          HHHHH   HHHHH          ","GKKKKKG  H E   H H E E HH        ","C     C H  E    H  E E   H       ","C I I CG   E   E     E    HAAAHHI","C  D  CG                  HAAAHHI","C I I CG     E   E E      HAAAHHI","C     C H  E    H  E E   H       ","GCCCCCG  H E   H H E E HH        ","          HHHHH   HHHHH          "},
        {"            HH     HH            ","GGGGGGG   HH  H   H  HH          ","GCCCCCG  H E   H H E E HH        ","GCCCCCG H      HHH      HH       ","GCCCCCG H       H       HH       ","GCCCCCG H      HHH      HH       ","GCCCCCG  H E   H H E E HH        ","GGGGGGG   HH  H   H  HH          ","            HH     HH            "},
        {"                                 ","            HH     HH            ","          HHHHH   HHHHH          ","         HHHHHH   HHHHHH         ","         HIIIIHH HHIIIIH         ","         HHHHHH   HHHHHH         ","          HHHHH   HHHHH          ","            HH     HH            ","                                 "},

    };
    // spotless:on

    private static final Layout LAYOUT = new Layout(
        3,
        4,
        1,
        baseStructure(structure_string).addElement('I', ofFrame(Materials.Steel))
            .build());

    public MTReactorLegacy(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    private MTReactorLegacy(String aName) {
        super(aName);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTReactorLegacy(mName);
    }

    @Override
    Layout layout() {
        return LAYOUT;
    }

    @Override
    void addReactorStructureInfo(MultiblockTooltipBuilder tt) {
        tt.addStructureDeprecatedLine()
            .addStructureInfo(StatCollector.translateToLocal("machine.mtreactor.structureinfo.legacy"))
            .beginStructureBlock(33, 8, 9, true)
            .addController(StatCollector.translateToLocal("gt.mbtt.structure.front_center_2nd_layer"))
            .addCasing("0-25", StatCollector.translateToLocal("gt.blockcasings2.9.name"), false)
            .addDynamoHatch(StatCollector.translateToLocal("gt.mbtt.structure.any_casing"), 1)
            .addOtherStructurePart(
                StatCollector.translateToLocal("machine.mtreactor.accesshatch.name"),
                StatCollector.translateToLocal("gt.mbtt.structure.any_casing"))
            .addOtherStructurePart(
                StatCollector.translateToLocal("machine.mtreactor.heathatch.name"),
                StatCollector.translateToLocal("gt.mbtt.structure.any_casing"))
            .addMaintenanceHatch(StatCollector.translateToLocal("gt.mbtt.structure.any_casing"), 1);
    }
}
