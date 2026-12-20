package com.MessTech.common.machine;

import static com.MessTech.common.machine.omega.OmegaShape.PIECE;
import static com.MessTech.common.machine.omega.OmegaShape.X_OFFSET;
import static com.MessTech.common.machine.omega.OmegaShape.Y_OFFSET;
import static com.MessTech.common.machine.omega.OmegaShape.Z_OFFSET;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.machine.Base.MTMultiThreadMachineBase;
import com.MessTech.common.machine.omega.OmegaShape;
import com.gtnewhorizon.structurelib.alignment.IAlignmentLimits;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.alignment.enumerable.Flip;
import com.gtnewhorizon.structurelib.alignment.enumerable.Rotation;
import com.gtnewhorizon.structurelib.structure.AutoPlaceEnvironment;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.IStructureElement;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.structure.StructureChecker;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrorRegistry;
import gregtech.api.util.GTCreativeHatchSource;
import gregtech.api.util.GTUtility;
import gregtech.api.util.HatchElementBuilder;
import gregtech.common.tileentities.machines.multi.beamcrafting.LHCModule;
import gregtech.common.tileentities.machines.multi.beamcrafting.MTEHatchAdvancedOutputBeamline;
import gtnhlanth.common.beamline.Particle;
import gtnhlanth.common.hatch.MTEHatchBeamlineConnector;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;

/** Structure and beam port ownership for the two rings and their detached central target. */
public abstract class OmegaStructureBase extends MTMultiThreadMachineBase<MTOmegaHadronCollider> {

    // ABC coordinates. With a south-facing controller, positive C goes north, towards CMS.
    private static final ForgeDirection[] EXTRACTION = { ForgeDirection.NORTH, ForgeDirection.SOUTH,
        ForgeDirection.EAST, ForgeDirection.WEST };
    private static final LHCModule[] MODULES = { LHCModule.EM, LHCModule.Weak, LHCModule.Strong, LHCModule.Grav };
    private static final int LANES = 8;
    private static final int CASING = Casings.ColliderCasing.getTextureId();

    protected MTEHatchInputBeamline sourceHatch;
    /** Pairs are CMS, ATLAS, ALICE, LHCb, ordered by local tangent (-5, +5) within each pair. */
    protected final MTEHatchInputBeamline[] returnHatches = new MTEHatchInputBeamline[LANES];
    protected final MTEHatchAdvancedOutputBeamline[] beamOutputs = new MTEHatchAdvancedOutputBeamline[LANES];

    private ExtendedFacing footprintFacing;
    private int footprintX, footprintZ;
    private long[] occupiedChunks;
    private boolean waitingForChunks;
    private boolean waitingForTarget;

    protected OmegaStructureBase(int id, String name, String regional) {
        super(id, name, regional);
    }

    protected OmegaStructureBase(String name) {
        super(name);
    }

    @Override
    protected IAlignmentLimits getInitialAlignmentLimits() {
        return (side, rotation, flip) -> side.offsetY == 0 && side != ForgeDirection.UNKNOWN
            && rotation == Rotation.NORMAL
            && flip == Flip.NONE;
    }

    private static final class Definition {

        private static final IStructureDefinition<MTOmegaHadronCollider> INSTANCE = create();

        private static IStructureDefinition<MTOmegaHadronCollider> create() {
            StructureDefinition.Builder<MTOmegaHadronCollider> builder = StructureDefinition.builder();
            OmegaShape.addShapes(builder);
            builder.addElement(
                'E',
                HatchElementBuilder.<MTOmegaHadronCollider>builder()
                    .atLeast(
                        HatchElement.Energy,
                        HatchElement.ExoticEnergy,
                        HatchElement.InputBus,
                        HatchElement.OutputBus,
                        HatchElement.InputHatch,
                        HatchElement.OutputHatch)
                    .casingIndex(CASING)
                    .hint(1)
                    .allowOnly(ForgeDirection.NORTH)
                    .buildAndChain(Casings.ColliderCasing.asElement()));
            builder.addElement('F', new BeamPort(-1, false, ForgeDirection.NORTH, 2));
            for (int lane = 0; lane < LANES; lane++) {
                ForgeDirection face = EXTRACTION[lane / 2];
                builder.addElement((char) ('a' + lane), new BeamPort(lane, false, face.getOpposite(), 3));
                builder.addElement((char) ('1' + lane), new BeamPort(lane, true, face, 4 + lane / 2));
            }
            return builder.build();
        }
    }

    /** Also initializes the shape inventory for the tooltip, which may be requested before first placement. */
    public static IStructureDefinition<MTOmegaHadronCollider> definition() {
        return Definition.INSTANCE;
    }

    @Override
    public IStructureDefinition<MTOmegaHadronCollider> getStructureDefinition() {
        return definition();
    }

    /**
     * The channel is defined by the position, not StructureLib traversal order. Use classes so that the hologram,
     * survival builder and actual validation all accept MessTech's wireless subclasses. Creative placement uses a
     * legacy environment without orientation data, so explicitly orient newly placed ports there too.
     */
    private static final class BeamPort implements IStructureElement<MTOmegaHadronCollider> {

        private final ForgeDirection direction;
        private final IStructureElement<MTOmegaHadronCollider> element;

        private BeamPort(int lane, boolean output, ForgeDirection direction, int hint) {
            this.direction = direction;
            element = HatchElementBuilder.<MTOmegaHadronCollider>builder()
                .hatchClass(output ? MTEHatchAdvancedOutputBeamline.class : MTEHatchInputBeamline.class)
                .description(
                    () -> output ? "gt.blockmachines.hatch.advancedbeamlineoutput.name"
                        : "gt.blockmachines.hatch.beamlineinput.name")
                .casingIndex(CASING)
                .hint(hint)
                .exclusive()
                .continueIfSuccess()
                .allowOnly(direction)
                .adder((machine, tile, casing) -> {
                    if (output) {
                        if (!(tile.getMetaTileEntity() instanceof MTEHatchAdvancedOutputBeamline port)) return false;
                        machine.beamOutputs[lane] = port;
                    } else {
                        if (!(tile.getMetaTileEntity() instanceof MTEHatchInputBeamline port)) return false;
                        if (lane < 0) machine.sourceHatch = port;
                        else machine.returnHatches[lane] = port;
                    }
                    return true;
                })
                .build();
        }

        private boolean aligned(MTOmegaHadronCollider machine, World world, int x, int y, int z) {
            return world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile && tile.getMetaTileEntity() != null
                && tile.getFrontFacing() == machine.getExtendedFacing()
                    .getWorldDirection(direction);
        }

        @Override
        public boolean check(MTOmegaHadronCollider machine, World world, int x, int y, int z) {
            return aligned(machine, world, x, y, z) && element.check(machine, world, x, y, z);
        }

        @Override
        public boolean couldBeValid(MTOmegaHadronCollider machine, World world, int x, int y, int z,
            ItemStack trigger) {
            return aligned(machine, world, x, y, z) && element.couldBeValid(machine, world, x, y, z, trigger);
        }

        @Override
        public List<String> getDescription(MTOmegaHadronCollider machine) {
            return element.getDescription(machine);
        }

        @Override
        public boolean spawnHint(MTOmegaHadronCollider machine, World world, int x, int y, int z, ItemStack trigger) {
            return element.spawnHint(machine, world, x, y, z, trigger);
        }

        @Override
        public boolean placeBlock(MTOmegaHadronCollider machine, World world, int x, int y, int z, ItemStack trigger) {
            // These fixed positions do not depend on hatch counts. Skip GT's per-port full structure scan.
            IGregTechTileEntity base = machine.getBaseMetaTileEntity();
            if (base == null) return false;
            var player = GTUtility.getFakePlayer(base);
            if (player == null) return false;
            AutoPlaceEnvironment env = AutoPlaceEnvironment
                .fromLegacy(GTCreativeHatchSource.instance, player, chat -> {});
            PlaceResult result = survivalPlaceBlock(machine, world, x, y, z, trigger, env);
            return result == PlaceResult.ACCEPT || result == PlaceResult.ACCEPT_STOP || result == PlaceResult.SKIP;
        }

        @Override
        public BlocksToPlace getBlocksToPlace(MTOmegaHadronCollider machine, World world, int x, int y, int z,
            ItemStack trigger, AutoPlaceEnvironment env) {
            return element.getBlocksToPlace(machine, world, x, y, z, trigger, env);
        }

        @Override
        public PlaceResult survivalPlaceBlock(MTOmegaHadronCollider machine, World world, int x, int y, int z,
            ItemStack trigger, AutoPlaceEnvironment env) {
            PlaceResult result = element.survivalPlaceBlock(machine, world, x, y, z, trigger, env);
            // GT skips a matching class regardless of facing. Mark misplaced ports without turning player hatches.
            if (result == PlaceResult.SKIP) return aligned(machine, world, x, y, z) ? result : PlaceResult.REJECT;
            if ((result == PlaceResult.ACCEPT || result == PlaceResult.ACCEPT_STOP)
                && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile) {
                ForgeDirection facing = machine.getExtendedFacing()
                    .getWorldDirection(direction);
                if (tile.getFrontFacing() != facing) tile.setFrontFacing(facing);
            }
            return result;
        }
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        sourceHatch = null;
        Arrays.fill(returnHatches, null);
        Arrays.fill(beamOutputs, null);
    }

    @Override
    public void checkMachine(IGregTechTileEntity base, ItemStack stack, List<StructureError> errors) {
        // GT's initial StructureChecker forcibly visits unloaded blocks. Avoid pulling in distant chunks, and do
        // not treat the (usually empty) area between the rings and the target as required structure.
        waitingForTarget = false;
        waitingForChunks = !allChunksLoaded(base);
        if (waitingForChunks) {
            errors.add(StructureErrorRegistry.BLOCK_NOT_LOADED);
            return;
        }
        if (!checkPiece(PIECE, X_OFFSET, Y_OFFSET, Z_OFFSET, errors)) {
            waitingForTarget = !targetIntact(base);
            return;
        }
        checkHasAnyEnergy(errors);
        if (!errors.isEmpty()) return;
        registerInput(sourceHatch);
        for (int lane = 0; lane < LANES; lane++) {
            registerInput(returnHatches[lane]);
            MTEHatchAdvancedOutputBeamline output = beamOutputs[lane];
            output.updateTexture(CASING);
            List<Particle> allowed = MODULES[lane / 2].acceptedParticles;
            output.setInitialParticleList(allowed);
            // GT initializes a filter once. Moving an already configured hatch to a different detector must
            // preserve shared blacklist entries without carrying over particles exclusive to the previous force.
            if (output.acceptedInputMap.size() != allowed.size() || !output.acceptedInputMap.keySet()
                .containsAll(allowed)) {
                output.acceptedInputMap.keySet()
                    .retainAll(allowed);
                for (Particle particle : allowed) output.acceptedInputMap.putIfAbsent(particle, true);
                output.markDirty();
            }
        }
    }

    private void registerInput(MTEHatchInputBeamline hatch) {
        hatch.updateTexture(CASING);
        addIfSmartInput(hatch);
    }

    private boolean allChunksLoaded(IGregTechTileEntity base) {
        ExtendedFacing facing = getExtendedFacing();
        int x = base.getXCoord(), z = base.getZCoord();
        if (occupiedChunks == null || footprintFacing != facing || footprintX != x || footprintZ != z) {
            int[] columns = OmegaShape.occupiedColumns();
            Set<Long> chunks = new HashSet<>();
            int[] abc = new int[3], xyz = new int[3];
            for (int i = 0; i < columns.length; i += 2) {
                abc[0] = columns[i];
                abc[2] = columns[i + 1];
                facing.getWorldOffset(abc, xyz);
                int cx = (x + xyz[0]) >> 4;
                int cz = (z + xyz[2]) >> 4;
                chunks.add(((long) cx << 32) | (cz & 0xFFFFFFFFL));
            }
            occupiedChunks = chunks.stream()
                .mapToLong(Long::longValue)
                .toArray();
            footprintFacing = facing;
            footprintX = x;
            footprintZ = z;
        }
        World world = base.getWorld();
        for (long chunk : occupiedChunks) {
            if (!world.blockExists((int) (chunk >> 32) << 4, base.getYCoord(), (int) chunk << 4)) return false;
        }
        return true;
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        if (base.isServerSide()) {
            // A chunk load need not emit a GT machine-block update. Recheck once when the full footprint returns.
            if (waitingForChunks && tick % 40 == 0 && allChunksLoaded(base)) mUpdate = 1;
            // There is no path for GT's block updates from the detached chamber to the controller. Check just
            // that piece periodically, staggered by location, and only request a full check on a status change.
            if ((mMachine || waitingForTarget) && (tick + base.getXCoord() * 31L + base.getZCoord()) % 100 == 0
                && targetIntact(base) != mMachine) {
                mUpdate = 1;
            }
        }
        super.onPostTick(base, tick);
    }

    private boolean targetIntact(IGregTechTileEntity base) {
        MTOmegaHadronCollider machine = (MTOmegaHadronCollider) this;
        StructureChecker<MTOmegaHadronCollider> probe = new StructureChecker<>(machine, false, null) {

            @Override
            public boolean visit(IStructureElement<MTOmegaHadronCollider> element, World world, int x, int y, int z,
                int a, int b, int c) {
                // Only a full check may bind ports or install smart input watchers.
                if (element instanceof BeamPort port) {
                    success = port.aligned(machine, world, x, y, z)
                        && world.getTileEntity(x, y, z) instanceof IGregTechTileEntity tile
                        && tile.getMetaTileEntity() instanceof MTEHatchInputBeamline;
                    return success;
                }
                return super.visit(element, world, x, y, z, a, b, c);
            }
        };
        getStructureDefinition().iterate(
            OmegaShape.TARGET,
            base.getWorld(),
            getExtendedFacing(),
            base.getXCoord(),
            base.getYCoord(),
            base.getZCoord(),
            OmegaShape.TARGET_X_OFFSET,
            OmegaShape.TARGET_Y_OFFSET,
            OmegaShape.TARGET_Z_OFFSET,
            probe);
        return probe.success;
    }

    /** Recheck tile identity before accessing the remote ends of a beam, including unload/reload at the same pos. */
    protected final boolean beamHatchesReady() {
        if (!mMachine || !allChunksLoaded(getBaseMetaTileEntity()) || !live(sourceHatch, ForgeDirection.NORTH)) {
            if (mMachine) onMachineBlockUpdate();
            return false;
        }
        for (int lane = 0; lane < LANES; lane++) {
            ForgeDirection direction = EXTRACTION[lane / 2];
            if (!live(beamOutputs[lane], direction) || !live(returnHatches[lane], direction.getOpposite())) {
                onMachineBlockUpdate();
                return false;
            }
        }
        return true;
    }

    private boolean live(MTEHatchBeamlineConnector hatch, ForgeDirection direction) {
        if (hatch == null || !hatch.isValid()) return false;
        IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
        return tile.getFrontFacing() == getExtendedFacing().getWorldDirection(direction) && tile.getWorld()
            .getTileEntity(tile.getXCoord(), tile.getYCoord(), tile.getZCoord()) == tile;
    }

    @Override
    public void construct(ItemStack trigger, boolean hintsOnly) {
        buildPiece(PIECE, trigger, hintsOnly, X_OFFSET, Y_OFFSET, Z_OFFSET);
    }

    @Override
    public int survivalConstruct(ItemStack trigger, int budget, ISurvivalBuildEnvironment environment) {
        if (mMachine) return -1;
        return survivalBuildPiece(PIECE, trigger, X_OFFSET, Y_OFFSET, Z_OFFSET, budget, environment, false, true);
    }
}
