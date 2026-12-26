package com.MessTech.common.machine.mega;

import static com.gtnewhorizon.structurelib.structure.StructureUtility.isAir;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlockAnyMeta;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofChain;
import static gregtech.api.enums.HatchElement.Energy;
import static gregtech.api.enums.HatchElement.ExoticEnergy;
import static gregtech.api.enums.HatchElement.InputBus;
import static gregtech.api.enums.HatchElement.InputHatch;
import static gregtech.api.enums.HatchElement.Maintenance;
import static gregtech.api.enums.HatchElement.Muffler;
import static gregtech.api.enums.HatchElement.OutputBus;
import static gregtech.api.enums.HatchElement.OutputHatch;

import net.minecraft.block.Block;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.HatchElementBuilder;
import gtPlusPlus.xmod.bop.blocks.BOPBlockRegistrator;
import kubatech.tileentity.gregtech.multiblock.MTEExtremeEntityCrusher;

/** The three models use the same material alphabet. H is a service port, R is a bottom rail input. */
final class MegaStructures {

    private MegaStructures() {}

    private static <T extends MTEMultiBlockBase> StructureDefinition.Builder<T> common(MegaShape shape) {
        int casing = Casings.SolidSteelMachineCasing.textureId;
        HatchElementBuilder<T> ports = HatchElementBuilder.<T>builder()
            .casingIndex(casing)
            .hint(1);
        if (shape == MegaShape.EVOLUTION) {
            ports.atLeast(OutputBus, OutputHatch, Energy.or(ExoticEnergy), InputBus);
        } else {
            ports.atLeast(InputBus, OutputBus, InputHatch, Energy.or(ExoticEnergy));
        }

        // Accept the maintenance/muffler positions shown in the preview without making upkeep mandatory.
        HatchElementBuilder<T> optional = HatchElementBuilder.<T>builder()
            .casingIndex(casing)
            .hint(1);
        if (shape == MegaShape.CULTIVATION) optional.anyOf(Maintenance, Muffler);
        else optional.anyOf(Maintenance);
        // Existing optional ports are valid, but the survival builder should never spend spare hatches on them.
        optional.shouldReject(machine -> true);
        return StructureDefinition.<T>builder()
            .addShape(MegaShape.MAIN, shape.read())
            .addElement('H', ports.buildAndChain(optional.build(), Casings.SolidSteelMachineCasing.asElement()))
            .addElement('S', Casings.SolidSteelMachineCasing.asElement())
            .addElement('W', Casings.AdvancedIridiumPlatedMachineCasing.asElement())
            .addElement('D', Casings.GraphiteModeratorCasing.asElement())
            .addElement('G', Casings.GrateMachineCasing.asElement())
            .addElement('V', Casings.AdvancedFilterCasing.asElement())
            .addElement('P', Casings.SteelPipeCasing.asElement())
            .addElement('U', Casings.PumpMachineCasing.asElement())
            .addElement('L', Casings.HypercoolerCasing.asElement())
            .addElement('y', Casings.YellowStripesBlockA.asElement());
    }

    private static <T extends MTEMultiBlockBase> StructureDefinition.Builder<T> production(MegaShape shape) {
        return MegaStructures.<T>common(shape)
            .addElement('I', Casings.CleanStainlessSteelMachineCasing.asElement())
            .addElement('M', Casings.MotorMachineCasing.asElement())
            .addElement('A', Casings.ElectrumFluxCoilBlock.asElement())
            .addElement('C', Casings.BronzePipeCasing.asElement());
    }

    static IStructureDefinition<MTFTLCultivationCenter> cultivation() {
        return MegaStructures.<MTFTLCultivationCenter>production(MegaShape.CULTIVATION)
            .addElement('O', Casings.InnerExoFoundrySiphonCasing.asElement())
            .addElement('T', Casings.UltimateStaticCasing.asElement())
            .addElement('F', Casings.SterileFarmCasing.asElement())
            .addElement('w', Casings.SterileWaterPlantCasing.asElement())
            .addElement('d', ofBlock(GregTechAPI.sBlockTintedGlass, 10))
            .addElement('m', ofBlock(GregTechAPI.sBlockTintedGlass, 8))
            .addElement('l', tree(BOPBlockRegistrator.log_Rainforest, 0))
            .addElement('f', tree(BOPBlockRegistrator.leaves_Rainforest, 4))
            .build();
    }

    private static <T> IStructureElement<T> tree(Block block, int meta) {
        return block == null ? isAir() : ofChain(ofBlockAnyMeta(block, meta), isAir());
    }

    static IStructureDefinition<MTEExtremeEntityCrusher> evolution() {
        return MegaStructures.<MTEExtremeEntityCrusher>common(MegaShape.EVOLUTION)
            .addElement('X', Casings.PrimaryExoFoundryCasing.asElement())
            .addElement('c', ofBlock(GregTechAPI.sBlockTintedGlass, 13))
            .addElement('p', Casings.MagTechCasing.asElement())
            .addElement('v', Casings.HighEnergyUltravioletEmitterCasing.asElement())
            .addElement('h', Casings.TPVCoilBlock.asElement())
            .addElement('r', Casings.RadiationProofMachineCasing.asElement())
            .addElement('a', Casings.AlchemicallyInertVoidCasing.asElement())
            .addElement('b', Casings.BioHazardSignBlock.asElement())
            .addElement('k', Casings.ContainmentFieldMachineCasing.asElement())
            .build();
    }

    static IStructureDefinition<MTLargeCircuitAssemblyChamber> circuit() {
        return MegaStructures.<MTLargeCircuitAssemblyChamber>production(MegaShape.CIRCUIT)
            .addElement('B', Casings.RobustTungstenSteelMachineCasing.asElement())
            .addElement('s', ofBlock(GregTechAPI.sBlockTintedGlass, 11))
            .addElement('J', Casings.BasicPhotolithographicFrameworkCasing.asElement())
            .addElement('Y', Casings.AssemblyLineCasing.asElement())
            .addElement('Z', Casings.AssemblerMachineCasing.asElement())
            .addElement('Q', Casings.ProcessorMachineCasing.asElement())
            .addElement('E', Casings.PreciseStationaryCasing.asElement())
            .addElement('N', Casings.NanochipMeshInterfaceCasing.asElement())
            .addElement('K', Casings.NanochipReinforcementCasing.asElement())
            .addElement('t', Casings.AwakenedDraconiumCoilBlock.asElement())
            .addElement(
                'R',
                HatchElementBuilder.<MTLargeCircuitAssemblyChamber>builder()
                    .atLeast(InputBus)
                    .adder(MTLargeCircuitAssemblyChamber::addRailInput)
                    .casingIndex(Casings.SolidSteelMachineCasing.textureId)
                    .allowOnly(ForgeDirection.DOWN)
                    .hint(2)
                    .buildAndChain(Casings.SolidSteelMachineCasing.asElement()))
            .build();
    }
}
