package com.MessTech.common.machine.omega;

import static net.minecraft.util.StatCollector.translateToLocal;

import gregtech.api.util.MultiblockTooltipBuilder;

public final class OmegaTooltip {

    private OmegaTooltip() {}

    public static MultiblockTooltipBuilder create() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        String panel = translateToLocal("machine.omega.structure.panel");
        String input = translateToLocal("gt.blockmachines.hatch.beamlineinput.name");
        String output = translateToLocal("gt.blockmachines.hatch.advancedbeamlineoutput.name");

        // All unused panel slots accept collider casings. Reserve at least one for power.
        int fixed = OmegaShape.count('C');
        String casings = fixed + "-" + (fixed + OmegaShape.count('E') - 1);
        tt.addMachineType(translateToLocal("machine.omega.machinetype"))
            .addInfo(translateToLocal("machine.omega.tooltip.desc"))
            .addInfo(translateToLocal("machine.omega.tooltip.flavour"))
            .addSeparator()
            .addInfo(translateToLocal("machine.omega.tooltip.beam.header"))
            .addInfo(translateToLocal("machine.omega.tooltip.beam.source"))
            .addInfo(translateToLocal("machine.omega.tooltip.beam.energy"))
            .addInfo(translateToLocal("machine.omega.tooltip.beam.yield"))
            .addInfo(translateToLocal("machine.omega.tooltip.beam.cost"))
            .addSeparator()
            .addInfo(translateToLocal("machine.omega.tooltip.routing.header"))
            .addInfo(translateToLocal("machine.omega.tooltip.routing.manual"))
            .addInfo(translateToLocal("machine.omega.tooltip.routing.auto"))
            .addInfo(translateToLocal("machine.omega.tooltip.routing.excess"))
            .addSeparator()
            .addInfo(translateToLocal("machine.omega.tooltip.craft.header"))
            .addInfo(translateToLocal("machine.omega.tooltip.craft.parallel"))
            .addInfo(translateToLocal("machine.omega.tooltip.craft.cadence"))
            .addInfo(translateToLocal("machine.omega.tooltip.craft.stock"))
            .addInfo(translateToLocal("machine.omega.tooltip.craft.colors"))
            .addInfo(translateToLocal("machine.omega.tooltip.details"))
            .addInfo(translateToLocal("machine.omega.tooltip.details.hint"))
            .beginStructureBlock(OmegaShape.WIDTH, OmegaShape.HEIGHT, OmegaShape.DEPTH, true)
            .addController(translateToLocal("machine.omega.structure.controller"))
            .addCasing(casings, translateToLocal("gt.blockcasings13.10.name"), false)
            .addCasing(count('S'), translateToLocal("gt.blockcasings8.7.name"), false)
            .addCasing(count('P'), translateToLocal("gt.blockcasings4.6.name"), false)
            .addCasing(count('Q'), translateToLocal("machine.omega.structure.coils"), false)
            .addCasing(
                count('G'),
                translateToLocal("gt.blockmachines.multimachine.beamcrafting.ttshieldaccglass"),
                false)
            .addCasing(
                count('A'),
                translateToLocal("gt.blockmachines.multimachine.beamcrafting.ttshieldacccasing"),
                false)
            .addCasing(count('D'), translateToLocal("gt.blockcasings5.8.name"), false)
            .addCasing(count('V'), translateToLocal("gt.blockcasings9.1.name"), false)
            .addCasing(count('B'), translateToLocal("gt.blockcasings13.11.name"), false)
            .addCasing(count('K'), translateToLocal("gt.blockcasings13.12.name"), false)
            .addCasing(count('I'), translateToLocal("gt.blockcasings13.13.name"), false)
            .addCasing(count('O'), translateToLocal("machine.omega.structure.lhcb"), false)
            .addCasing(count('T'), translateToLocal("gt.blockcasings2.5.name"), false)
            .addCasing(count('U'), translateToLocal("gt.blockcasings.15.name"), false)
            .addCasing(count('L'), translateToLocal("gt.blockcasings4.7.name"), false)
            .addEnergyHatch("1+", panel, 1)
            .addInputAny("0+", panel, 1)
            .addOutputAny("0+", panel, 1)
            .addMiscHatch("1", input, translateToLocal("machine.omega.structure.source"), 2)
            .addMiscHatch("8", input, translateToLocal("machine.omega.structure.return"), 3)
            .addMiscHatch("8", output, translateToLocal("machine.omega.structure.outputs"), 4, 5, 6, 7)
            .toolTipFinisher();
        return tt;
    }

    private static String count(char symbol) {
        return Integer.toString(OmegaShape.count(symbol));
    }
}
