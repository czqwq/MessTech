package com.MessTech.common.machine.tardis;

import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;
import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER_Y;
import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER_Z;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.machine.Base.MTMultiMachineBase;
import com.gtnewhorizon.structurelib.StructureLibAPI;
import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.enumerable.Flip;
import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import gregtech.api.GregTechAPI;
import gregtech.api.casing.Casings;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.threads.RunnableMachineUpdate;
import gregtech.api.util.HatchElementBuilder;
import gregtech.common.blocks.ItemMachines;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IRecipeProcessingAwareHatch;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchSteamBusInput;

/** StructureLib owns the five live ports. The casing volume is visited one world chunk at a time. */
abstract class TardisStructure extends MTMultiMachineBase<MTTardisBox> {

    private static final String PORTS = "ports";
    private static final int OFFSET = 9;
    private static final String SCANNING = "machine.tardis.structure.scanning";
    private TardisSurvey survey;
    private TardisBuilder builder;
    private boolean portsReady;

    TardisStructure(int id, String name, String regional) {
        super(id, name, regional);
    }

    TardisStructure(String name) {
        super(name);
    }

    private enum Port {

        BUS(MTEHatchInputBus.class, "machine.tardis.port.bus"),
        HATCH(MTEHatchInput.class, "machine.tardis.port.hatch"),
        ITEMS(MTEHatchOutputBusME.class, "machine.tardis.port.items"),
        FLUIDS(MTEHatchOutputME.class, "machine.tardis.port.fluids");

        private final Class<? extends IMetaTileEntity> type;
        private final String key;

        Port(Class<? extends IMetaTileEntity> type, String key) {
            this.type = type;
            this.key = key;
        }

        boolean accepts(IMetaTileEntity mte) {
            if (!type.isInstance(mte)) return false;
            if (this == ITEMS || this == FLUIDS) return true;
            // Do not debit a shadow copy of a stocking bus, a crafting buffer or a deferred ME transaction.
            return !(mte instanceof IDualInputHatch || mte instanceof IRecipeProcessingAwareHatch
                || mte instanceof MTEHatchInputBusME
                || mte instanceof MTEHatchInputME
                || mte instanceof MTEHatchSteamBusInput);
        }

        IStructureElement<MTTardisBox> element() {
            return HatchElementBuilder.<MTTardisBox>builder()
                .hatchClass(type)
                .hatchItemFilterAnd(machine -> stack -> accepts(ItemMachines.getMetaTileEntity(stack)))
                .shouldSkip((machine, tile) -> accepts(tile.getMetaTileEntity()))
                .description(() -> key)
                .hint(ordinal() + 1)
                .casingIndex(Casings.InfiniteSpacetimeEnergyBoundaryCasing.getTextureId())
                .exclusive()
                .continueIfSuccess()
                .allowOnly(ForgeDirection.NORTH)
                .adder((machine, tile, casing) -> {
                    if (!accepts(tile.getMetaTileEntity())) return false;
                    return switch (this) {
                        case BUS -> machine.addInputBusToMachineList(tile, casing);
                        case HATCH -> machine.addInputHatchToMachineList(tile, casing);
                        case ITEMS -> machine.addOutputBusToMachineList(tile, casing);
                        case FLUIDS -> machine.addOutputHatchToMachineList(tile, casing);
                    };
                })
                .build();
        }
    }

    private static final class Ports {

        private static final IStructureDefinition<MTTardisBox> DEFINITION = StructureDefinition.<MTTardisBox>builder()
            .addShape(PORTS, new String[][] { { "B  H  H  ~   O   F" } })
            .addElement('B', Port.BUS.element())
            .addElement('H', Port.HATCH.element())
            .addElement('O', Port.ITEMS.element())
            .addElement('F', Port.FLUIDS.element())
            .build();
    }

    @Override
    public IStructureDefinition<MTTardisBox> getStructureDefinition() {
        return Ports.DEFINITION;
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        return (side, rotation, flip) -> side.offsetY == 0 && side != ForgeDirection.UNKNOWN
            && rotation == Rotation.NORMAL
            && flip == Flip.NONE;
    }

    private TardisLayout layout(IGregTechTileEntity tile) {
        ForgeDirection facing = getExtendedFacing().getDirection();
        return TardisLayout.at(tile.getXCoord(), tile.getYCoord(), tile.getZCoord(), facing.offsetX, facing.offsetZ);
    }

    private boolean prepare(IGregTechTileEntity tile) {
        if (!(tile.getWorld() instanceof WorldServer server) || GregTechAPI.isDummyWorld(server)) return false;
        TardisLayout layout = layout(tile);
        if (survey != null && (survey.world != server || !layout.equals(survey.layout))) release();
        if (!layout.fits(server.getHeight())) return false;
        if (survey == null) survey = new TardisSurvey(layout, server);
        return true;
    }

    @Override
    public void checkMachine(IGregTechTileEntity tile, ItemStack stack, List<StructureError> errors) {
        repairMachine();
        mSoftMallet = true;
        portsReady = false;
        if (!prepare(tile)) {
            errors.add(StructureErrors.of("machine.tardis.structure.height"));
            return;
        }
        if (!checkPiece(PORTS, OFFSET, 0, 0, errors)) return;
        portsReady = livePorts();
        if (!portsReady) {
            errors.add(StructureErrors.of("machine.tardis.structure.ports"));
            return;
        }
        // EOH's NEI map lists only planet items. The physical bus must also accept arrays and circuits.
        mInputBusses.get(0).mRecipeMap = null;
        if (building()) errors.add(StructureErrors.of("machine.tardis.structure.building"));
        else if (!survey.ready() && problem() != null) problem().report(errors);
        else if (!survey.ready()) errors.add(StructureErrors.of(SCANNING));
    }

    private boolean livePorts() {
        return mInputBusses.size() == 1 && mInputHatches.size() == 2
            && mOutputBusses.size() == 1
            && mOutputHatches.size() == 1
            && mInputBusses.get(0)
                .isValid()
            && mInputHatches.get(0)
                .isValid()
            && mInputHatches.get(1)
                .isValid()
            && mOutputBusses.get(0)
                .isValid()
            && mOutputHatches.get(0)
                .isValid();
    }

    final boolean operational() {
        return mMachine && portsReady && survey != null && survey.ready() && livePorts();
    }

    final boolean building() {
        return builder != null && builder.creative();
    }

    final int built() {
        return builder == null ? 0 : builder.processed();
    }

    final int checked() {
        return survey == null ? 0 : survey.checked();
    }

    final TardisSurvey.Problem problem() {
        if (builder != null && builder.problem() != null) return builder.problem();
        return survey == null ? null : survey.problem();
    }

    @Override
    public void onPostTick(IGregTechTileEntity tile, long tick) {
        if (tile.isServerSide()) {
            if (survey != null && !layout(tile).equals(survey.layout)) {
                release();
                checkStructure(true, tile);
            }
            if (building()) {
                builder.build(Integer.MAX_VALUE, null);
                if (!building()) finishBuild(tile);
            }
            if (survey != null) {
                if (survey.consumePortChange() || (portsReady && !livePorts()) || (!portsReady && tick % 100 == 0)) {
                    checkStructure(true, tile);
                }
                if (portsReady && !building()) {
                    TardisSurvey.Problem previous = survey.problem();
                    survey.tick(tick);
                    if (survey.ready() && builder != null) {
                        builder.close();
                        builder = null;
                    }
                    if (survey.ready() != mMachine || previous != survey.problem()) checkStructure(true, tile);
                }
                // During a bounded scan GT must neither run a recipe nor disable the controller on startup.
                if (!mMachine && (building() || (portsReady && problem() == null))) {
                    mStartUpCheck = Math.max(2, mStartUpCheck);
                    mProgresstime = mMaxProgresstime = 0;
                }
            }
        }
        super.onPostTick(tile, tick);
    }

    @Override
    public void construct(ItemStack trigger, boolean hintsOnly) {
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (hintsOnly) {
            buildPiece(PORTS, trigger, true, OFFSET, 0, 0);
            localHints(tile.getWorld(), layout(tile));
            return;
        }
        if (!tile.isServerSide() || mMachine || !prepare(tile)) return;
        if (building()) {
            builder.close();
            checkStructure(true, tile);
            return;
        }
        boolean updates = RunnableMachineUpdate.isCurrentThreadEnabled();
        RunnableMachineUpdate.setCurrentThreadEnabled(false);
        try {
            buildPiece(PORTS, trigger, false, OFFSET, 0, 0);
        } finally {
            RunnableMachineUpdate.setCurrentThreadEnabled(updates);
        }
        if (builder == null) builder = new TardisBuilder(survey.layout, survey.world);
        builder.startCreative();
        checkStructure(true, tile);
    }

    private static void localHints(World world, TardisLayout layout) {
        if (!layout.fits(world.getHeight())) return;
        TardisBlueprint plan = TardisBlueprint.get();
        // Keep a useful doorway-sized hologram. Spawning 9.8 million particles would freeze the client.
        for (int x = -12; x <= 12; x++) {
            for (int z = CONTROLLER_Z - 3; z <= CONTROLLER_Z + 1; z++) {
                for (int y = CONTROLLER_Y - 3; y <= CONTROLLER_Y + 4; y++) {
                    int id = plan.material(x, y, z);
                    if (id == 0 || id >= CONTROLLER) continue;
                    TardisMaterial material = TardisMaterial.get(id);
                    StructureLibAPI.hintParticle(
                        world,
                        layout.worldX(x, z),
                        layout.floor() + y,
                        layout.worldZ(x, z),
                        material.block(),
                        material.meta());
                }
            }
        }
    }

    @Override
    public int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        IGregTechTileEntity tile = getBaseMetaTileEntity();
        if (budget <= 0 || env == null || !prepare(tile) || building()) return 0;
        int ports = survivalBuildPiece(PORTS, trigger, OFFSET, 0, 0, budget, env, false);
        if (ports >= 0) return ports;
        if (builder == null) builder = new TardisBuilder(survey.layout, survey.world);
        int placed = builder.build(budget, env);
        if (placed < 0 || builder.problem() != null) finishBuild(tile);
        return placed;
    }

    private void finishBuild(IGregTechTileEntity tile) {
        if (builder.problem() == null) {
            builder.close();
            builder = null;
        }
        survey.retry();
        checkStructure(true, tile);
    }

    private void release() {
        if (builder != null) builder.close();
        if (survey != null) survey.close();
        survey = null;
        builder = null;
        portsReady = false;
        mMachine = false;
        mStartUpCheck = 1;
    }

    @Override
    public void onUnload() {
        release();
        super.onUnload();
    }

    @Override
    public void onRemoval() {
        release();
        super.onRemoval();
    }
}
