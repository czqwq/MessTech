package com.MessTech.common.machine;

import static com.MessTech.common.util.Utils.filterValidMTEs;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import javax.annotation.Nonnull;

import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.explosion.MTExplosionDE;
import com.MessTech.common.gui.MTReactorGui;
import com.MessTech.common.machine.Base.MTGeneratorMultiBase;
import com.MessTech.common.machine.hatch.MTReactorAccessHatch;
import com.MessTech.common.machine.hatch.MTReactorCoolantInputHatch;
import com.MessTech.common.machine.hatch.MTReactorHeatHatch;
import com.MessTech.common.machine.hatch.MTReactorHotCoolantOutputHatch;
import com.MessTech.common.process.MTProcessHandler;
import com.MessTech.common.util.ExtraShutdownReason;
import com.MessTech.init.Config;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.casing.Casings;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Mods;
import gregtech.api.enums.SoundResource;
import gregtech.api.enums.Textures;
import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.IIconContainer;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.structure.error.StructureErrors;
import gregtech.api.util.GTModHandler;
import gregtech.api.util.GTUtility;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.IGTHatchAdder;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.shutdown.ShutDownReason;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;
import ic2.api.reactor.IReactor;
import ic2.api.reactor.IReactorComponent;
import ic2.core.IC2DamageSource;
import ic2.core.init.MainConfig;
import ic2.core.util.ConfigUtil;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;

/**
 * MessTech nuclear reactor, porting IC2's reactor mechanics:
 * <ul>
 * <li>Each 9x6 page of a {@link MTReactorAccessHatch} is an independent grid; every 20 ticks both IC2 passes run (heat,
 * then energy) with per-page heat and heat effect modifier. The ceiling comes from the single
 * {@link MTReactorHeatHatch}, not from the components - except plating heat added on top
 * ({@link MTReactorHeatSystem#addMaxHeat(int)}).</li>
 * <li>The heat cycle runs in {@link #onPostTick}, not {@code checkProcessing}, so it continues with the machine off
 * (that is how the heat controls cool a hot reactor); only the fuel and energy passes are gated by the power
 * switch.</li>
 * <li>85% heat: ignite surroundings; 70%: irradiate; 100%: 30 s meltdown countdown, then the page explodes with power
 * from {@code influenceExplosion} ({@link MTReactorHeatSystem}).</li>
 * <li>Energy ({@code output * 5 EU/t * balance/energy/generator/nuclear}, {@link #getEuPerOutput()}) leaves through
 * dynamo hatches.</li>
 * </ul>
 */
public class MTReactor extends MTGeneratorMultiBase<MTReactor> implements ISurvivalConstructable {

    /**
     * IC2 reactor tick rate: one component cycle every 20 ticks. The heat system keeps its own copy of the constant.
     */
    public static final int CYCLE_TICKS = MTReactorHeatSystem.CYCLE_TICKS;
    /**
     * IC2's own EU/t conversion, before the pack's balance factor:
     * {@code TileEntityNuclearReactorElectric#getOfferedEnergy()} returns
     * {@code output * 5.0F * balance/energy/generator/nuclear}.
     */
    private static final float IC2_EU_PER_OUTPUT = 5.0F;
    /**
     * MessTech balance decision: doubles the ported IC2 output. Not read from any config, so it is named rather than
     * left as a literal - see {@code docs/GT5U-NOTES.md} section 15.
     */
    private static final int MESSTECH_OUTPUT_MULTIPLIER = 2;
    /** Simulated reactor cycles used by the stability prediction, i.e. how far ahead the GUI can look. */
    private static final int STABILITY_PREDICTION_CYCLES = 20;
    /**
     * Material cycles a measured projection is reused for. The multi-cycle extrapolation is display-only (GUI/Waila
     * "cycles to meltdown") and a cycle is one second, so re-measuring it on every cycle spent most of the machine's
     * CPU on a number nobody reads at that rate; between re-fits the cached countdown is decremented once per cycle,
     * which shows the same thing for a page that keeps heating up.
     */
    private static final int STABILITY_REFIT_CYCLES = 5;
    /** A projection this close to the ceiling is re-measured every cycle, so the alarm is never stale. */
    private static final int STABILITY_URGENT_CYCLES = 3;
    /**
     * While the reactor does not produce, IC2's fuel rods skip the heat pass ({@code produceEnergy()} is false), so the
     * prediction has nothing to re-measure but a slowly bleeding store; it runs on this slower clock instead of on
     * every
     * cycle. A layout change (see {@link #computeShapeSignature()}) bypasses the throttle.
     */
    private static final int IDLE_PREDICTION_REFRESH_CYCLES = 20;
    /**
     * Ticks between two locked-slot auto input/output passes. One material cycle is enough for the normal path (that
     * is when the components changed); a reactor soft stop polls every tick, see {@link #onPostTick}.
     */
    private static final int AUTO_MATCH_INTERVAL_TICKS = CYCLE_TICKS;

    public static float getEuPerOutput() {
        if (MainConfig.get() == null) return IC2_EU_PER_OUTPUT * 2 * 5;
        return IC2_EU_PER_OUTPUT * ConfigUtil.getFloat(MainConfig.get(), "balance/energy/generator/nuclear")
            * MESSTECH_OUTPUT_MULTIPLIER;
    }

    // region Controller face
    /**
     * Face art from GoodGenerator's neutron activator ({@code MTENeutronActivator}): its four icons, idle and running,
     * each with the glow layer drawn on top. They are looked up by path in the gregtech assets; the two glow icons are
     * optional, as in the source machine. See {@link #getTexture}.
     */
    private static final IIconContainer FACE_NEUTRON_ACTIVATOR_OFF = Textures.BlockIcons
        .custom(Mods.GregTech.resourceDomain, "icons/NeutronActivator_Off");
    private static final IIconContainer FACE_NEUTRON_ACTIVATOR_OFF_GLOW = Textures.BlockIcons
        .customOptional(Mods.GregTech.resourceDomain, "icons/NeutronActivator_Off_GLOW");
    private static final IIconContainer FACE_NEUTRON_ACTIVATOR_ON = Textures.BlockIcons
        .custom(Mods.GregTech.resourceDomain, "icons/NeutronActivator_On");
    private static final IIconContainer FACE_NEUTRON_ACTIVATOR_ON_GLOW = Textures.BlockIcons
        .customOptional(Mods.GregTech.resourceDomain, "icons/NeutronActivator_On_GLOW");
    // endregion

    // region Hatch element
    /** Custom structure element letting the template-style structure accept reactor access hatches. */
    public static final IHatchElement<MTReactor> REACTOR_ACCESS_HATCH = new IHatchElement<MTReactor>() {

        @Override
        public List<Class<? extends IMetaTileEntity>> mteClasses() {
            return Collections.singletonList(MTReactorAccessHatch.class);
        }

        @Override
        public IGTHatchAdder<? super MTReactor> adder() {
            return MTReactor::addReactorAccessHatchToMachineList;
        }

        @Override
        public String name() {
            return "mt_reactor_access_hatch";
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal("machine.mtreactor.accesshatch.name");
        }

        @Override
        public String getDescriptionLangKey() {
            return "machine.mtreactor.accesshatch.name";
        }

        @Override
        public long count(MTReactor t) {
            return t.getReactorAccessHatchCount();
        }
    };

    /**
     * Custom structure element for the coolant input hatch of the fluid mode. Declared above the
     * {@link #LAYOUT} static initializer, which reads all four {@code REACTOR_*} elements: a static field
     * may not be referenced before its own declaration.
     */
    public static final IHatchElement<MTReactor> REACTOR_COOLANT_INPUT = new IHatchElement<MTReactor>() {

        @Override
        public List<Class<? extends IMetaTileEntity>> mteClasses() {
            return Collections.singletonList(MTReactorCoolantInputHatch.class);
        }

        @Override
        public IGTHatchAdder<? super MTReactor> adder() {
            return MTReactor::addReactorCoolantInputToMachineList;
        }

        @Override
        public String name() {
            return "mt_reactor_coolant_input";
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal("machine.mtreactor.coolantinput.name");
        }

        @Override
        public String getDescriptionLangKey() {
            return "machine.mtreactor.coolantinput.name";
        }

        @Override
        public long count(MTReactor t) {
            return t.mReactorCoolantInputs.size();
        }
    };

    /** Custom structure element for the hot coolant output hatch of the fluid mode. */
    public static final IHatchElement<MTReactor> REACTOR_COOLANT_OUTPUT = new IHatchElement<MTReactor>() {

        @Override
        public List<Class<? extends IMetaTileEntity>> mteClasses() {
            return Collections.singletonList(MTReactorHotCoolantOutputHatch.class);
        }

        @Override
        public IGTHatchAdder<? super MTReactor> adder() {
            return MTReactor::addReactorCoolantOutputToMachineList;
        }

        @Override
        public String name() {
            return "mt_reactor_coolant_output";
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal("machine.mtreactor.coolantoutput.name");
        }

        @Override
        public String getDescriptionLangKey() {
            return "machine.mtreactor.coolantoutput.name";
        }

        @Override
        public long count(MTReactor t) {
            return t.mReactorCoolantOutputs.size();
        }
    };

    /** Custom structure element letting the structure accept exactly one reactor heat control hatch. */
    public static final IHatchElement<MTReactor> REACTOR_HEAT_HATCH = new IHatchElement<MTReactor>() {

        @Override
        public List<Class<? extends IMetaTileEntity>> mteClasses() {
            return Collections.singletonList(MTReactorHeatHatch.class);
        }

        @Override
        public IGTHatchAdder<? super MTReactor> adder() {
            return MTReactor::addReactorHeatHatchToMachineList;
        }

        @Override
        public String name() {
            return "mt_reactor_heat_hatch";
        }

        @Override
        public String getDisplayName() {
            return StatCollector.translateToLocal("machine.mtreactor.heathatch.name");
        }

        @Override
        public String getDescriptionLangKey() {
            return "machine.mtreactor.heathatch.name";
        }

        @Override
        public long count(MTReactor t) {
            return t.getReactorHeatHatchCount();
        }
    };
    // endregion

    // region Structure
    protected static final String STRUCTURE_PIECE_MAIN = "main";

    // Layers from top to bottom, rows from the controller face to the rear (docs/reactor/preview.html).
    // spotless:off
    @SuppressWarnings("SpellCheckingInspection")
    private static final String[][] STRUCTURE = {
        { "                         ", "                         ", "                         ",
          "                         ", "                         ", "          N N N          ",
          "                         ", "          N N N          ", "                         ",
          "          N N N          ", "                         ", "                         ",
          "                         ", "                         ", "                         " },
        { "                         ", "                         ", "                         ",
          "                         ", "           DDD           ", "          ELELE          ",
          "         DLLLLLD         ", "         DELLLED         ", "         DLLLLLD         ",
          "          ELELE          ", "           DDD           ", "                         ",
          "                         ", "                         ", "                         " },
        { "                         ", "                         ", "                         ",
          "          LLGLL          ", "         HHHHHHH         ", "        LHEHEHEHL        ",
          "        LHHHHHHHL        ", "        GHEHLHEHG        ", "        LHHHHHHHL        ",
          "        LHEHEHEHL        ", "         HHHHHHH         ", "          LLGLL          ",
          "                         ", "                         ", "                         " },
        { "                         ", "                         ", "          HDDDH          ",
          "         HDDDDDH         ", "        HDDDDDDDH        ", "       HDDEDEDEDDH       ",
          "       DDDDDDDDDDD       ", "  PPPH DDDEDLDEDDD HPPP  ", "       DDDDDDDDDDD       ",
          "  PPPH HDDEDEDEDDH HPPP  ", "        HDDDDDDDH        ", "         HDDDDDH         ",
          "          HDDDH          ", "                         ", "                         " },
        { "                         ", "          HNNNH          ", "          DDDDD          ",
          "        FL     LF        ", "        L  MMM  L        ", "       D  BHBHB  D       ",
          "       D MHHPHHM D       ", " HPH PPPPPBPLPBPPPPP HPH ", " NNN   D MHHPHHM D   NNN ",
          " HPH PPPPPBHBHBPPPPP HPH ", "        L  MMM  L        ", "        FL     LF        ",
          "          DDDDD          ", "                         ", "                         " },
        { "                         ", "          FAAAF          ", "         HH   HH         ",
          "        HH     HH        ", "       HH  MMM  HH       ", "      FH  B B B  HF      ",
          "HDLDH HL M  P  M LH HDLDH", "LEEEL HL MBPLPBM LH LEEEL", "LEEEL HL M  P  M LH LEEEL",
          "LEEEL FH  B B B  HF LEEEL", "HDLDH  HH  MMM  HH  HDLDH", "        HH     HH        ",
          "         HHLLLHH         ", "          FHHHF          ", "                         " },
        { "                         ", "          LAAAL          ", "          L   L          ",
          "        HD     DH        ", "        D  MMM  D        ", "       L  B B B  L       ",
          "HNNNH  A M  P  M A  HNNNH", "N E N  A MBPLPBM A  N E N", "NEEEN  A M  P  M A  NEEEN",
          "N E N  L  B B B  L  N E N", "HNNNH   D  MMM  D   HNNNH", "        HD     DH        ",
          "          LAAAL          ", "                         ", "                         " },
        { "                         ", "          LAAAL          ", "          L   L          ",
          "        HD     DH        ", "        D  MMM  D        ", "       L  B B B  L       ",
          "FNNNH  A M  P  M A  HNNNF", "N E N  A MBPLPBM A  N E N", "NEEEN  A M  P  M A  NEEEN",
          "N E N  L  B B B  L  N E N", "FNNNH   D  MMM  D   HNNNF", "        HD     DH        ",
          "          LAAAL          ", "                         ", "                         " },
        { "         HLFGFLH         ", "         HLLLLLH         ", "         HLAAALH         ",
          "        GD     DG        ", "        D  MMM  D        ", "      HEEEB B BEEEH      ",
          "CNNNH  A M  P  M A  HNNNC", "C EEEH A MBPLPBM A HEEE C", "CEEEN  A M  P  M A  NEEEC",
          "C EEEH L EB B BE L HEEE C", "CNNNH   DE MMM ED   HNNNC", "      HEEE     EEEH      ",
          "          LAAAL          ", "                         ", "                         " },
        { "         HKKKKKH         ", "         DDDDDDD         ", "         DDDDDDD         ",
          "        HD     DH        ", "        D  MMM  D        ", "      EL  B B B  LE      ",
          "CLGLH  A M  P  M A  HLGLC", "C E LE A MBPLPBM A EL E C", "CEEEL  A M  P  M A  LEEEC",
          "C E LE L  B B B  L EL E C", "CLGLH   D  MMM  D   HLGLC", "      E HD     DH E      ",
          "          LAAAL          ", "                         ", "                         " },
        { "        FGKKKKKGF        ", "         DDDDDDD         ", "         DDDDDDD         ",
          "        HD     DH        ", "        D  MMM  D        ", "     EEL  B B B  LEE     ",
          "CCCCHE H M  P  M H EHCCCC", "C E DE H MBPLPBM H ED E C", "CEEED  H M  P  M H  DEEEC",
          "C E DE L  B B B  L ED E C", "CCCCHE  D  MMM  D  EHCCCC", "     EE HD     DH EE     ",
          "          LHHHL          ", "          HHHHH          ", "          HHHHH          " },
        { "        CLKKKKKLC        ", "        HDDDDDDDH        ", "        HDDDDDDDH        ",
          "        HH     HH        ", "       HH  MMM  HH       ", "      FH  B B B  HF      ",
          "CCCCH HL M  P  M LH HCCCC", "C E DHHL MBPLPBM LHHD E C", "CEEED HL M  P  M LH DEEEC",
          "C E DHFH  B B B  HFHD E C", "CCCCH  HH  MMM  HH  HCCCC", "        HH     HH        ",
          "         HHLLLHH         ", "          HHHHH          ", "          HJJJH          " },
        { "        CLKK~KKLC        ", "        HDDDDDDDH        ", "        HDDDDDDDH        ",
          "        FL     LF        ", "        L  MMM  L        ", "       D  BHBHB  D       ",
          "CCCCH  D MHHPHHM D  HCCCC", "C EEEEEEEEBPLPBEEEEEEEE C", "CEEED  D MHHPHHM D  DEEEC",
          "C EEEEEEEEBHBHBEEEEEEEE C", "CCCCH   L  MMM  L   HCCCC", "        FL     LF        ",
          "          DDDDD          ", "          HHHHH          ", "          FJJJF          " },
        { "        CLKKKKKLC        ", "        HDDDDDDDH        ", "        HDDDDDDDH        ",
          "        HHHHHHHHH        ", "        HHHHHHHHH        ", "       HHHHHHHHHHH       ",
          "CCCCH  HHHHHHHHHHH  HCCCC", "CEEED  HHHHHHHHHHH  DEEEC", "CEEED  HHHHHHHHHHH  DEEEC",
          "CEEED  HHHHHHHHHHH  DEEEC", "CCCCH   HHHHHHHHH   HCCCC", "        HHHHHHHHH        ",
          "          HHHHH          ", "          HHHHH          ", "          HJJJH          " },
        { "        LLLLLLLLL        ", "        LLLLLLLLL        ", "        LLLLLLLLL        ",
          "       LLLLLLLLLLL       ", "      LLLLLLLLLLLLL      ", "LFFFLLLLLLLLLLLLLLLLLFFFL",
          "LHHHHHHLLLLLLLLLLLHHHHHHL", "LHHHHHHLLLLLLLLLLLHHHHHHL", "LHHHHHHLLLLLLLLLLLHHHHHHL",
          "LHHHHHHLLLLLLLLLLLHHHHHHL", "LHHHHHHLLLLLLLLLLLHHHHHHL", "LFFFLLLLLLLLLLLLLLLLLFFFL",
          "        LLLLLLLLL        ", "         LLLLLLL         ", "          LLLLL          " }
    };
    // spotless:on

    /** Keep each definition and its controller origin together for checks, hints and survival construction. */
    record Layout(int horizontal, int vertical, int depth, IStructureDefinition<MTReactor> definition) {}

    private static final Layout LAYOUT = new Layout(
        12,
        12,
        0,
        baseStructure(STRUCTURE).addElement('L', Casings.GraphiteModeratorCasing.asElement())
            .addElement('M', Casings.FrostProofMachineCasing.asElement())
            .addElement('N', Casings.GrateMachineCasing.asElement())
            .addElement('P', Casings.BronzePipeCasing.asElement())
            .build());

    static StructureDefinition.Builder<MTReactor> baseStructure(String[][] shape) {
        return StructureDefinition.<MTReactor>builder()
            .addShape(STRUCTURE_PIECE_MAIN, transpose(shape))
            .addElement('A', Casings.BorosilicateGlassAny.asElement())
            .addElement('B', Casings.MVSolenoidSuperconductorCoil.asElement())
            .addElement(
                'C',
                HatchElementBuilder.<MTReactor>builder()
                    .atLeast(HatchElement.InputHatch, REACTOR_ACCESS_HATCH, REACTOR_COOLANT_INPUT)
                    .casingIndex(Casings.SolidSteelMachineCasing.textureId)
                    .hint(1)
                    .buildAndChain(
                        ofBlock(
                            Casings.SolidSteelMachineCasing.getBlock(),
                            Casings.SolidSteelMachineCasing.getBlockMeta())))
            .addElement('D', Casings.SolidSteelMachineCasing.asElement())
            .addElement('E', Casings.SteelPipeCasing.asElement())
            .addElement('F', Casings.YellowStripesBlockA.asElement())
            .addElement('G', Casings.RadioactiveHazardSignBlock.asElement())
            .addElement('H', Casings.TurbineCasing.asElement())
            .addElement(
                'J',
                HatchElementBuilder.<MTReactor>builder()
                    .atLeast(HatchElement.Dynamo.or(HatchElement.ExoticDynamo))
                    .casingIndex(Casings.SolidSteelMachineCasing.textureId)
                    .hint(2)
                    .buildAndChain(
                        ofBlock(
                            Casings.SolidSteelMachineCasing.getBlock(),
                            Casings.SolidSteelMachineCasing.getBlockMeta())))
            .addElement(
                'K',
                HatchElementBuilder.<MTReactor>builder()
                    .atLeast(REACTOR_HEAT_HATCH, HatchElement.OutputBus, HatchElement.InputBus, REACTOR_COOLANT_OUTPUT)
                    .casingIndex(Casings.SolidSteelMachineCasing.textureId)
                    .hint(3)
                    .buildAndChain(
                        ofBlock(
                            Casings.SolidSteelMachineCasing.getBlock(),
                            Casings.SolidSteelMachineCasing.getBlockMeta())));
    }
    // endregion

    // region Reactor state
    public final List<MTReactorAccessHatch> mReactorAccessHatches = new ArrayList<>();
    /** The single heat control hatch (the structure rejects zero or more than one). */
    public final List<MTReactorHeatHatch> mReactorHeatHatches = new ArrayList<>();
    /** Coolant input hatches of the fluid (wet) mode. */
    public final List<MTReactorCoolantInputHatch> mReactorCoolantInputs = new ArrayList<>();
    public final List<MTReactorCoolantOutputProxy> mReactorCoolantOutputs = new ArrayList<>();
    /** Per-page heat, meltdown countdown and passive/fluid heat exchange. See {@link MTReactorHeatSystem}. */
    private final MTReactorHeatSystem mHeat = new MTReactorHeatSystem(this);
    /** EU/t currently emitted through dynamo hatches (IC2 keeps the output constant between cycles). */
    private long mReactorEUPerTick = 0;
    /** Ticks until the next IC2 reactor material cycle. */
    private int mReactorCycleTicks = 0;
    /** True once the machine could run at the start of the last tick (everything but the power switch). */
    private boolean mLastCouldRun = false;
    /** True while a page is at or over its ceiling; no output until the countdown resolves. */
    private boolean mReactorMeltingDown = false;
    /** Multi-cycle prediction for the GUI/Waila: cycles left before the meltdown, or -1. */
    private int mCyclesToMeltdown = -1;
    /**
     * Layout fingerprint (which component sits in which slot, plus the lock states, wear ignored): a change re-fits
     * the projection immediately instead of waiting for {@link #STABILITY_REFIT_CYCLES}.
     */
    private int mShapeSignature = 0;
    /** True once a projection was measured; false on a fresh machine and after a data load. */
    private boolean mProjectionFitted = false;
    /** Material cycles since the last measured projection, the throttle's clock. */
    private int mProjectionAge = 0;
    /** Ticks until the next locked-slot auto input/output pass. */
    private int mAutoMatchCooldown = 0;
    /** True when the hatch lists changed, so {@link #mSortedHatches} has to be rebuilt. */
    private boolean mHatchesDirty = true;
    /** Ticks until the next liveness sweep of {@link #mSortedHatches}. */
    private int mHatchPollTicks = 0;
    /** Game tick the slot scan below was taken on (see {@link #refreshSlotScan()}). */
    private long mSlotScanTick = Long.MIN_VALUE;
    /** One locked slot holding something other than its remembered type. */
    private boolean mScanMissingLocked = false;
    /** One locked slot at or below its auto-output threshold. */
    private boolean mScanLowLocked = false;
    /** Occupied reactor slots across every page, counted by the same scan. */
    private int mScanComponentCount = 0;
    /** Enables automatic input/output of every locked access hatch slot. Default on. */
    private boolean mAutoMatchTarget = true;
    /** Locked slots the next heat pass is predicted to destroy. */
    private final List<DoomedSlot> mNextCycleDestroyed = new ArrayList<>();
    /** True when any locked slot would be destroyed by the next heat cycle. */
    private boolean mNextCycleDoomed = false;
    /** Access hatches sorted by coordinates, refreshed once per material cycle. */
    private final List<MTReactorAccessHatch> mSortedHatches = new ArrayList<>();
    /** Adapter exposing the processed page to IC2 reactor components. */
    private final ReactorContext mReactorContext = new ReactorContext();
    // endregion

    public MTReactor(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
    }

    public MTReactor(String aName) {
        super(aName);
    }

    @Override
    protected @NotNull MTEMultiBlockBaseGui<?> getGui() {
        return new MTReactorGui(this);
    }

    /**
     * Runs the heat cycle, the meltdown countdown and the EU bookkeeping, none of which {@code runMachine} reaches
     * with the machine switched off.
     */
    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (aBaseMetaTileEntity != null && aBaseMetaTileEntity.isServerSide()) {
            refreshHatches();
            // Re-derive the ceiling only after the refresh above: when it rebuilt, the lists were just taken from the
            // live structure, and a ceiling collected earlier would rescale onto the previous hatch's value for one
            // cycle.
            //
            // Guarded by mMachine: on a broken shape getReactorHeatCapacity() falls back to the EV default, and that
            // ceiling change would rescale the store and grant a fresh 30 s grace window - pulling one casing would
            // defuse a running meltdown.
            if (mMachine) {
                mHeat.onCapacityChanged(getReactorHeatCapacity());
            }
            boolean couldRun = couldRun();
            mLastCouldRun = couldRun;
            mReactorMeltingDown = mHeat.isCountdownActive();
            if (!couldRun) {
                // No fuel path at all: the machine must not advertise EU or output it.
                mReactorEUPerTick = 0;
            }
            // Heat bleeding is per game tick, so it works while the machine is switched off or paused; only the
            // ingredients need a real material cycle, which is what the power switch gates.
            if (mHeat.tick()) markDirty();
            // A page whose grace window ran out detonates here, before any material work of this tick.
            if (explodeExpiredCountdowns(aTick)) {
                super.onPostTick(aBaseMetaTileEntity, aTick);
                return;
            }
            if (mReactorCycleTicks <= 0) {
                if (runMaterialCycle(aTick)) {
                    // A page detonated; the structure is being removed, so do not report anything else this tick.
                    super.onPostTick(aBaseMetaTileEntity, aTick);
                    return;
                }
                // The cycle just changed the components: re-check the locked slots right away.
                mAutoMatchCooldown = 0;
            } else {
                mReactorCycleTicks--;
            }
            // A reactor soft stop is the only state in which a locked slot can be fixed between two cycles and has to
            // be picked up at once, so it polls every tick; otherwise one pass per material cycle is enough.
            boolean softStopped = aBaseMetaTileEntity.wasShutdown()
                && isReactorSoftStopReason(aBaseMetaTileEntity.getLastShutDownReason());
            if (mAutoMatchTarget && !mReactorAccessHatches.isEmpty() && --mAutoMatchCooldown <= 0) {
                mAutoMatchCooldown = softStopped ? 1 : AUTO_MATCH_INTERVAL_TICKS;
                if (processAutoMatchTarget()) {
                    // Inventory changed; the prediction was measured on the previous one, so both the doomed set and
                    // the projection are stale, and so is the slot scan of this tick. Let the controller re-check
                    // immediately.
                    invalidateSlotScan();
                    refreshPrediction();
                    scheduleRecipeCheckImmediate();
                }
            }
            // While paused for a locked-component problem, poll for a manual/automatic fix.
            if (softStopped) {
                scheduleRecipeCheckImmediate();
            }
        }
        super.onPostTick(aBaseMetaTileEntity, aTick);
    }

    private static boolean isReactorSoftStopReason(ShutDownReason reason) {
        if (reason == null) return false;
        String key = reason.getKey();
        return "reactor_component_missing".equals(key) || "reactor_component_low".equals(key);
    }

    /** True when the structure, the components and the power switch all allow the reactor to run. */
    private boolean couldRun() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !base.isAllowedToWork()) return false;
        if (hasMissingLockedComponents() || hasLowOrDoomedLockedComponents()) return false;
        if (mHeat.isFluidMode() && (hasNoCoolantInput() || mReactorCoolantOutputs.isEmpty())) {
            return false;
        }
        return true;
    }

    private boolean hasNoCoolantInput() {
        for (MTReactorCoolantInputHatch hatch : mReactorCoolantInputs) {
            if (hatch != null) return false;
        }
        return true;
    }

    /** Block-coordinate order of the access hatches; all three keys, so the page order is stable across a reload. */
    private static final Comparator<MTReactorAccessHatch> HATCH_ORDER = Comparator
        .comparingInt(
            (MTReactorAccessHatch hatch) -> hatch.getBaseMetaTileEntity()
                .getXCoord())
        .thenComparingInt(
            hatch -> hatch.getBaseMetaTileEntity()
                .getYCoord())
        .thenComparingInt(
            hatch -> hatch.getBaseMetaTileEntity()
                .getZCoord());

    /**
     * Keeps {@link #mSortedHatches} in step with the live hatches without allocating per tick: the list can only
     * change when the structure re-checked (which clears the hatch list, so {@link #mHatchesDirty} is set) or when a
     * hatch died, and the latter is swept once per {@link #CYCLE_TICKS} ticks. Rebuilding it on every tick cost a fresh
     * {@link ArrayList}, a fresh composed {@link Comparator} and a fresh {@link java.util.HashMap} in
     * {@link MTReactorHeatSystem#retainOnly(Iterable)} - three allocations per second per reactor for nothing.
     */
    private void refreshHatches() {
        if (!mHatchesDirty && --mHatchPollTicks > 0) return;
        mHatchPollTicks = CYCLE_TICKS;
        int live = 0;
        for (MTReactorAccessHatch hatch : mReactorAccessHatches) {
            if (hatch == null) continue;
            IGregTechTileEntity base = hatch.getBaseMetaTileEntity();
            if (base == null || base.isDead()) {
                mHatchesDirty = true;
                continue;
            }
            live++;
        }
        if (!mHatchesDirty && live == mSortedHatches.size()) return;
        rebuildHatches();
    }

    /**
     * Rebuilds the sorted access-hatch list and prunes the heat store.
     * <p>
     * Pruning only runs on a formed structure: on a broken shape the lists are legitimately empty, and pruning there
     * would wipe the heat store and cancel a running countdown one tick after a casing was removed. A hatch that really
     * is gone is still forgotten on the first successful re-check.
     */
    private void rebuildHatches() {
        List<MTReactorAccessHatch> sorted = new ArrayList<>(mReactorAccessHatches.size());
        for (MTReactorAccessHatch hatch : mReactorAccessHatches) {
            if (hatch == null) continue;
            IGregTechTileEntity base = hatch.getBaseMetaTileEntity();
            if (base == null || base.isDead()) continue;
            sorted.add(hatch);
        }
        sorted.sort(HATCH_ORDER);
        mSortedHatches.clear();
        mSortedHatches.addAll(sorted);
        mHatchesDirty = false;
        invalidateSlotScan();
        if (mMachine) {
            mHeat.retainOnly(sorted);
        }
        int totalPages = getTotalPageCount();
        if (totalPages > MTReactorHeatSystem.MAX_PAGES) {
            // The structure cannot offer this many pages: a layout this class does not model, where a silent truncation
            // would skip the tail pages' heat effects entirely.
            softStopReactor(ExtraShutdownReason.TOO_MANY_PAGES);
        }
    }

    public boolean isAutoMatchTarget() {
        return mAutoMatchTarget;
    }

    public void setAutoMatchTarget(boolean value) {
        if (this.mAutoMatchTarget == value) return;
        this.mAutoMatchTarget = value;
        markDirty();
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) {
            // Auto mode requires input/output buses, so re-evaluate the structure immediately.
            checkStructure(true, base);
        }
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTReactor(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GT_MACHINES_LARGE_TURBINES_LOOP;
    }

    Layout layout() {
        return LAYOUT;
    }

    @Override
    public IStructureDefinition<MTReactor> getStructureDefinition() {
        return layout().definition();
    }

    @Override
    public void construct(ItemStack stackSize, boolean hintsOnly) {
        Layout layout = layout();
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, layout.horizontal(), layout.vertical(), layout.depth());
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        Layout layout = layout();
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            layout.horizontal(),
            layout.vertical(),
            layout.depth(),
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        // Energy always leaves through dynamo hatches; the wireless output mode of the generator base is not used.
        setEnableWirelessFunc(false);
        Layout layout = layout();
        if (!checkPiece(STRUCTURE_PIECE_MAIN, layout.horizontal(), layout.vertical(), layout.depth(), errors)) return;
        checkHasAnyDynamo(errors);
        if (mReactorAccessHatches.isEmpty()) {
            errors.add(StructureErrors.of("machine.mtreactor.structure.error.missing_access_hatch"));
        }
        // Exactly one heat control hatch sets the ceiling: duplicates are rejected instead of silently picking one, so
        // the player can tell which ceiling is in effect.
        if (mReactorHeatHatches.isEmpty()) {
            errors.add(StructureErrors.of("machine.mtreactor.structure.error.missing_heat_hatch"));
        } else if (mReactorHeatHatches.size() > 1) {
            errors.add(StructureErrors.of("machine.mtreactor.structure.error.too_many_heat_hatch"));
        }
        checkAccessHatchTier(errors);
        // The fluid (wet) mode needs both hatches and the auto input/output mode both buses; a missing one is a soft
        // shutdown (see checkProcessing), not an invalid structure, so the machine keeps its shape while the player
        // builds them. A missing locked component is likewise a soft shutdown.
        if (mAutoMatchTarget) {
            if (mInputBusses.isEmpty()) {
                errors.add(StructureErrors.of("machine.mtreactor.structure.error.missing_input_bus"));
            }
            if (mOutputBusses.isEmpty()) {
                errors.add(StructureErrors.of("machine.mtreactor.structure.error.missing_output_bus"));
            }
        }
    }

    /**
     * A heat control hatch caps the tier of its access hatches (UIV access + EV heat is illegal). The controller
     * decides
     * this, not the data-only hatch.
     */
    private void checkAccessHatchTier(List<StructureError> errors) {
        if (mReactorHeatHatches.isEmpty() || mReactorAccessHatches.isEmpty()) return;
        int maxTier = getHeatControlTier();
        for (MTReactorAccessHatch hatch : mReactorAccessHatches) {
            if (hatch == null) continue;
            if (hatch.mTier > maxTier) {
                errors.add(StructureErrors.of("machine.mtreactor.structure.error.access_hatch_tier"));
                return;
            }
        }
    }

    @Override
    public void clearHatches() {
        super.clearHatches();
        mReactorAccessHatches.clear();
        mReactorHeatHatches.clear();
        mReactorCoolantInputs.clear();
        mReactorCoolantOutputs.clear();
        // The sorted view is rebuilt from the lists above, and the heat store is pruned there (once, not per tick).
        mHatchesDirty = true;
        // The stored heat is deliberately NOT dropped here: clearHatches() runs at the start of every re-check (after
        // any
        // block update, and from setFluidMode / setAutoMatchTarget), so dropping it would wipe the heat state - and a
        // running countdown - several times a minute. refreshHatches() -> mHeat.retainOnly(live) prunes exactly and
        // continuously, forgetting only genuinely gone hatches.
    }

    /**
     * Structure adder for {@link #REACTOR_ACCESS_HATCH}. Like every regular GT hatch it switches to the multiblock
     * casing texture (and therefore its color) once the multiblock recognises it.
     */
    public boolean addReactorAccessHatchToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity metaTileEntity = aTileEntity.getMetaTileEntity();
        if (!(metaTileEntity instanceof MTReactorAccessHatch hatch)) return false;
        hatch.updateTexture(aBaseCasingIndex);
        if (!mReactorAccessHatches.contains(hatch)) {
            mReactorAccessHatches.add(hatch);
            mHatchesDirty = true;
        }
        return true;
    }

    public long getReactorAccessHatchCount() {
        return mReactorAccessHatches.size();
    }

    /** Structure adder for {@link #REACTOR_HEAT_HATCH}. */
    public boolean addReactorHeatHatchToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity metaTileEntity = aTileEntity.getMetaTileEntity();
        if (!(metaTileEntity instanceof MTReactorHeatHatch hatch)) return false;
        hatch.updateTexture(aBaseCasingIndex);
        if (!mReactorHeatHatches.contains(hatch)) {
            mReactorHeatHatches.add(hatch);
        }
        return true;
    }

    public long getReactorHeatHatchCount() {
        return mReactorHeatHatches.size();
    }

    /** Structure adder for the coolant input hatch of the fluid mode. */
    public boolean addReactorCoolantInputToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity metaTileEntity = aTileEntity.getMetaTileEntity();
        if (!(metaTileEntity instanceof MTReactorCoolantInputHatch hatch)) return false;
        hatch.updateTexture(aBaseCasingIndex);
        if (!mReactorCoolantInputs.contains(hatch)) {
            mReactorCoolantInputs.add(hatch);
        }
        return true;
    }

    /** Structure adder for the hot coolant output hatch of the fluid mode. */
    public boolean addReactorCoolantOutputToMachineList(IGregTechTileEntity aTileEntity, int aBaseCasingIndex) {
        if (aTileEntity == null) return false;
        IMetaTileEntity metaTileEntity = aTileEntity.getMetaTileEntity();
        if (!(metaTileEntity instanceof MTReactorHotCoolantOutputHatch hatch)) return false;
        for (MTReactorCoolantOutputProxy existing : mReactorCoolantOutputs) {
            if (existing.hatch == hatch) return true;
        }
        mReactorCoolantOutputs.add(new MTReactorCoolantOutputProxy(hatch, aBaseCasingIndex));
        return true;
    }

    /**
     * Heat ceiling from the installed heat control hatch. No hatch (incomplete structure) -> the EV value, so the GUI
     * and the stability simulation always show a number; several hatches -> the lowest ceiling wins.
     */
    public int getReactorHeatCapacity() {
        boolean found = false;
        int capacity = Integer.MAX_VALUE;
        for (MTReactorHeatHatch hatch : mReactorHeatHatches) {
            if (hatch == null) continue;
            found = true;
            capacity = Math.min(capacity, hatch.getHeatCapacity());
        }
        if (!found) return MTReactorHeatHatch.DEFAULT_HEAT_CAPACITY;
        return Math.min(capacity, MTReactorHeatSystem.MAX_HEAT_CAPACITY);
    }

    /**
     * Tier of the installed heat control hatch, or the lowest supported tier while none is installed. Drives the
     * passive cooling rate and the access hatch tier limit.
     */
    public int getHeatControlTier() {
        int tier = MTReactorHeatHatch.MIN_TIER;
        for (MTReactorHeatHatch hatch : mReactorHeatHatches) {
            if (hatch == null) continue;
            tier = Math.max(tier, hatch.getHeatControlTier());
        }
        return tier;
    }

    public MTReactorHeatSystem getHeatSystem() {
        return mHeat;
    }

    // region Locked slot auto input / output

    public boolean hasMissingLockedComponents() {
        refreshSlotScan();
        return mScanMissingLocked;
    }

    /** True when a locked component is at/below its output threshold, or would be destroyed next cycle. */
    public boolean hasLowOrDoomedLockedComponents() {
        if (mNextCycleDoomed) return true;
        refreshSlotScan();
        return mScanLowLocked;
    }

    /**
     * Drops the cached slot scan, for the two things that can change it inside one tick: a rebuilt hatch list and the
     * auto input/output pass.
     */
    private void invalidateSlotScan() {
        mSlotScanTick = Long.MIN_VALUE;
    }

    /**
     * One sweep over every page slot, cached for the current game tick: {@link #couldRun()}, {@code checkProcessing()},
     * the GUI sync values and every Waila poll ask the same three questions about the same slots, and each used to walk
     * all of them on its own - up to six full passes per tick per reactor, all of them reading the same arrays.
     * <p>
     * Two questions are answered here instead of by the hatch: the component count (an occupied slot is an occupied
     * slot, the hatch exposes exactly the same indices) and the low/doomed-locked threshold, which lives here because
     * the threshold is a reactor policy. {@link MTReactorAccessHatch#hasMissingLockedComponents()} keeps its own
     * definition and is called as is.
     */
    private void refreshSlotScan() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        long now = base == null ? Long.MIN_VALUE : base.getTimer();
        if (now != Long.MIN_VALUE) {
            if (now == mSlotScanTick) return;
            mSlotScanTick = now;
        }
        mScanMissingLocked = false;
        mScanLowLocked = false;
        mScanComponentCount = 0;
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch == null) continue;
            if (hatch.hasMissingLockedComponents()) mScanMissingLocked = true;
            int slots = hatch.getSlotCount();
            for (int slot = 0; slot < slots; slot++) {
                ItemStack stack = hatch.getSlotStack(slot);
                if (stack == null) continue;
                mScanComponentCount++;
                if (mScanLowLocked || !hatch.isSlotLocked(slot)) continue;
                if (MTReactorAccessHatch.getDurabilityFraction(stack) <= hatch.getSlotThreshold(slot)) {
                    mScanLowLocked = true;
                }
            }
        }
    }

    /**
     * Moves finished or about-to-be-destroyed components out to the output buses and refills empty locked slots from
     * the
     * input buses. A locked slot with a <b>full durability</b> component is never pre-emptively output: a fresh
     * component
     * predicted to die next cycle means the layout is wrong and swapping it cannot help, so the machine stays
     * soft-stopped instead of consuming input.
     *
     * @return true when a locked slot changed
     */
    private boolean processAutoMatchTarget() {
        boolean changed = false;
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            IGregTechTileEntity base = hatch.getBaseMetaTileEntity();
            if (base == null) continue;
            for (int page = 0; page < hatch.getPageCount(); page++) {
                for (int localSlot = 0; localSlot < MTReactorAccessHatch.SLOTS_PER_PAGE; localSlot++) {
                    int slot = page * MTReactorAccessHatch.SLOTS_PER_PAGE + localSlot;
                    if (!hatch.isSlotLocked(slot)) continue;
                    ItemStack memory = hatch.getSlotMemory(slot);
                    if (memory == null) continue;
                    int threshold = hatch.getSlotThreshold(slot);
                    ItemStack current = hatch.getSlotStack(slot);
                    // Pull a doomed component before the fatal cycle, but only when it already lost durability.
                    boolean doomed = current != null && isDoomed(hatch, page, localSlot)
                        && MTReactorAccessHatch.getDurabilityFraction(current) < 100.0D;

                    if (current != null && (doomed || shouldAutoOutput(current, memory, threshold))) {
                        if (addOutputAtomic(current.copy())) {
                            hatch.setSlotStack(slot, null);
                            current = null;
                            changed = true;
                        }
                    }
                    if (current == null && tryAutoInput(hatch, slot, memory, threshold)) {
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    private boolean isDoomed(MTReactorAccessHatch hatch, int page, int localSlot) {
        if (mNextCycleDestroyed.isEmpty()) return false;
        ChunkCoordinates key = key(hatch);
        for (DoomedSlot doomed : mNextCycleDestroyed) {
            if (doomed.page == page && doomed.localSlot == localSlot && doomed.owner.equals(key)) return true;
        }
        return false;
    }

    /**
     * A locked slot is emptied when the item is no longer the remembered type (a depleted fuel rod, for example) or
     * when its remaining durability is <b>less than or equal to</b> the configured percentage.
     */
    private static boolean shouldAutoOutput(ItemStack current, ItemStack memory, int threshold) {
        if (current == null || memory == null) return false;
        if (!MTReactorAccessHatch.isSameItemType(current, memory)) return true;
        if (!(current.getItem() instanceof IReactorComponent)) return true;
        return MTReactorAccessHatch.getDurabilityFraction(current) <= threshold;
    }

    private boolean tryAutoInput(MTReactorAccessHatch hatch, int slot, ItemStack memory, int threshold) {
        for (MTEHatchInputBus bus : filterValidMTEs(mInputBusses)) {
            int circuitSlot = bus.getCircuitSlot();
            for (int i = 0; i < bus.getSizeInventory(); i++) {
                if (i == circuitSlot) continue;
                ItemStack candidate = bus.getStackInSlot(i);
                if (!canAutoInput(hatch, slot, candidate, memory, threshold)) continue;
                ItemStack extracted = bus.decrStackSize(i, 1);
                if (extracted != null) {
                    hatch.setSlotStack(slot, extracted);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean canAutoInput(MTReactorAccessHatch hatch, int slot, ItemStack candidate, ItemStack memory,
        int threshold) {
        if (candidate == null || memory == null) return false;
        if (!MTReactorAccessHatch.isSameItemType(candidate, memory)) return false;
        if (!(candidate.getItem() instanceof IReactorComponent)) return false;
        if (!hatch.isItemValidForSlot(slot, candidate)) return false;
        return MTReactorAccessHatch.getDurabilityFraction(candidate) > threshold;
    }
    // endregion

    // region Processing

    @Override
    public boolean isEnablePerfectOverclock() {
        return false;
    }

    @Override
    protected float getSpeedBonus() {
        return 1;
    }

    @Override
    public int getMaxParallelRecipes() {
        return 1;
    }

    @Nonnull
    @Override
    public CheckRecipeResult checkProcessing() {
        // The heat cycle lives in onPostTick; this method only reports the generating state and the locked-component
        // soft stops. It must not run heat math: it is skipped entirely while the machine is switched off.
        if (hasMissingLockedComponents()) {
            softStopReactor(ExtraShutdownReason.MISS_REACTOR_COMPONENT);
            return CheckRecipeResultRegistry.NO_FUEL_FOUND;
        }
        if (hasLowOrDoomedLockedComponents()) {
            softStopReactor(ExtraShutdownReason.REACTOR_COMPONENT_LOW);
            return CheckRecipeResultRegistry.NO_FUEL_FOUND;
        }
        if (mHeat.isFluidMode() && (hasNoCoolantInput() || mReactorCoolantOutputs.isEmpty())) {
            softStopReactor(ExtraShutdownReason.MISS_COOLANT_HATCH);
            return CheckRecipeResultRegistry.NO_FUEL_FOUND;
        }
        clearReactorSoftStop();

        if (mReactorMeltingDown || mReactorEUPerTick <= 0) {
            // A meltdown in progress or an idle core: no generation, but the shape stays so the countdown can still be
            // cancelled and the residual heat can still bleed off.
            mMaxProgresstime = 0;
            lEUt = 0;
            return CheckRecipeResultRegistry.NO_FUEL_FOUND;
        }
        // Keep ticking even without output so residual heat keeps cooling/exploding like an IC2 reactor does.
        return startGenerating(mReactorEUPerTick, 1, null, null);
    }

    /** Pauses the reactor and shows a shutdown reason without disabling the machine. */
    private void softStopReactor(ShutDownReason reason) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null) {
            base.setShutDownReason(reason);
            base.setShutdownStatus(true);
        }
        lEUt = 0;
        mMaxProgresstime = 0;
    }

    private void clearReactorSoftStop() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.wasShutdown()) {
            base.setShutdownStatus(false);
            base.setShutDownReason(ShutDownReasonRegistry.NONE);
        }
    }

    /** Sorted, live view of the access hatches, refreshed once per tick by {@link #refreshHatches()}. */
    private List<MTReactorAccessHatch> getSortedReactorHatches() {
        return mSortedHatches;
    }

    /**
     * Stable block-coordinate key of one hatch. Delegated to the hatch, which caches the object: the heat store keys
     * every page lookup on it, and those lookups run inside the component loops, so allocating a
     * {@link ChunkCoordinates} per call was per-chamber garbage.
     */
    private static ChunkCoordinates key(MTReactorAccessHatch hatch) {
        return hatch == null ? null : hatch.mtReactorKey();
    }

    /**
     * Runs one full IC2 material cycle: every page is visited once, on the tick the cycle comes around. All pages run
     * in
     * one pass instead of over the 20 ticks, which keeps the page cursor trivial and matches IC2's single-grid reactor:
     * one burst of work every {@value #CYCLE_TICKS} ticks. The burst does <b>not</b> delay the meltdown countdown,
     * which runs on an absolute tick deadline ({@link MTReactorHeatSystem#armCountdown}): 30 s stay 30 real seconds
     * however many pages there are.
     *
     * @return true when a page detonated
     */
    private boolean runMaterialCycle(long now) {
        mHeat.refreshCountdownClock(now);
        boolean melting = mHeat.isCountdownActive();
        boolean allowOutput = mLastCouldRun;
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch == null) continue;
            for (int page = 0; page < hatch.getPageCount(); page++) {
                if (hatch.isPageEmpty(page)) {
                    mHeat.clearCountdown(hatch, page);
                    continue;
                }
                tickPage(hatch, page, melting, allowOutput);
            }
        }
        finishCycle(now);
        return false;
    }

    /**
     * One page's material tick.
     *
     * @param melting     the core is already dying, so no more energy is produced
     * @param allowOutput the machine may run (power switch on, components complete); when false the heat pass still
     *                    runs but the energy pass is skipped, so a stopped reactor neither produces EU nor charges its
     *                    dynamos ({@code produceEnergy()} semantics).
     */
    private void tickPage(MTReactorAccessHatch hatch, int page, boolean melting, boolean allowOutput) {
        // A removed plating has to stop contributing immediately, so this page's bonus is re-collected from scratch.
        mHeat.resetPageBonus(hatch, page);
        mReactorContext.bind(hatch, page);
        processPage(melting, allowOutput);
        // The heat effect modifier belongs to the page, so the world effects have to take the hem of the hottest page,
        // not whatever page happened to be bound last.
        if (mHeat.getPageHeat(hatch, page) >= mHeat.getHottestHeat()) {
            mHottestHem = mReactorContext.hem;
        }
        int overflow = releaseCoolantHeat();
        if (overflow > 0) {
            // The fluid loop could not absorb the component heat; IC2 pushes half of it back onto the core.
            mHeat.addPageHeat(hatch, page, overflow);
        }
    }

    /** The IC2 component passes of one page: heat first, then energy unless the core is not producing. */
    private void processPage(boolean melting, boolean allowOutput) {
        if (melting || !allowOutput) {
            processChambers(true);
            mReactorContext.pageOutput = 0.0F;
            return;
        }
        processChambers(false);
        mPendingOutput += mReactorContext.pageOutput;
    }

    /**
     * Publishes the cycle's accumulated output, refreshes the prediction and runs the world heat effects once for the
     * whole reactor.
     */
    private void finishCycle(long now) {
        mReactorEUPerTick = mLastCouldRun ? (long) (mPendingOutput * getEuPerOutput()) : 0L;
        mPendingOutput = 0.0F;
        mReactorCycleTicks = CYCLE_TICKS;
        refreshPrediction();
        armCountdowns(now);
        // IC2's world effects (ignite / irradiate / evaporate water / ignite wood) are a property of the whole core,
        // not of one page, so they run once per cycle on the hottest page's ratio.
        int limit = Math.max(1, mHeat.getEffectiveMaxHeat());
        if (mHeat.getHottestHeat() > 0) {
            applyHeatEffects((float) mHeat.getHottestHeat() / (float) limit, mHottestHem <= 0.0F ? 1.0F : mHottestHem);
        }
        markDirty();
    }

    /**
     * Starts the grace window of every page that is at or over its own ceiling. A page that is already counting down
     * keeps its original deadline, so keeping the heat pinned at the ceiling cannot postpone the meltdown forever.
     */
    private void armCountdowns(long now) {
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch == null) continue;
            for (int page = 0; page < hatch.getPageCount(); page++) {
                if (hatch.isPageEmpty(page)) {
                    mHeat.clearCountdown(hatch, page);
                    continue;
                }
                if (mHeat.getPageHeat(hatch, page) >= mHeat.getPageMaxHeat(hatch, page)) {
                    mHeat.armCountdown(hatch, page, now);
                } else {
                    mHeat.clearCountdown(hatch, page);
                }
            }
        }
    }

    /**
     * Detonates the pages whose grace window ran out. Must not depend on resolving the hatch from the live structure:
     * {@code findHatch} returns null on a broken shape, which would drop the expired entry and let pulling one casing
     * defuse the meltdown. The blast is anchored on the controller and no component influence is found, so it is the
     * base power.
     *
     * @return true when a page exploded
     */
    private boolean explodeExpiredCountdowns(long now) {
        List<MTReactorHeatSystem.ArmedPage> expired = mHeat.takeExpiredCountdowns(now);
        if (expired.isEmpty()) return false;
        // One blast is enough: the first expired page detonates the whole machine, exactly as the in-cycle path did.
        MTReactorHeatSystem.ArmedPage first = expired.get(0);
        explodeReactor(findHatch(first.owner), first.page, mHottestHem <= 0.0F ? 1.0F : mHottestHem);
        return true;
    }

    /** The access hatch at these coordinates, or null while the structure is broken. */
    private MTReactorAccessHatch findHatch(ChunkCoordinates key) {
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            ChunkCoordinates own = key(hatch);
            if (own != null && own.equals(key)) return hatch;
        }
        return null;
    }

    /**
     * Exactly IC2's {@code processChambers()}: heat pass first, then the energy pass.
     *
     * @param heatPassOnly true to only run the heat pass, used by the stability prediction
     */
    private void processChambers(boolean heatPassOnly) {
        int passes = heatPassOnly ? 1 : 2;
        for (int pass = 0; pass < passes; pass++) {
            boolean heatRun = pass == 0;
            for (int y = 0; y < MTReactorAccessHatch.PAGE_HEIGHT; y++) {
                for (int x = 0; x < MTReactorAccessHatch.PAGE_WIDTH; x++) {
                    ItemStack stack = mReactorContext.getItemAt(x, y);
                    if (stack != null && stack.getItem() instanceof IReactorComponent component) {
                        component.processChamber(mReactorContext, stack, x, y, heatRun);
                    }
                }
            }
        }
    }

    // endregion

    // region Heat prediction

    /**
     * Refreshes the prediction: the single simulated cycle the reactor's own logic needs always, the display-only
     * multi-cycle projection only when its throttle allows it.
     * <p>
     * {@link #mNextCycleDoomed} / {@link #mNextCycleDestroyed} gate the locked-component soft stop, so one heat pass
     * per page is part of the machine's logic. {@link #mReactorStable} / {@link #mCyclesToMeltdown} only feed the GUI
     * and Waila and used to cost up to 19 further heat passes per page every cycle (a cycle is one second), hence the
     * throttle in {@link #STABILITY_REFIT_CYCLES}.
     */
    private void refreshPrediction() {
        int shape = computeShapeSignature();
        boolean shapeChanged = !mProjectionFitted || shape != mShapeSignature;
        boolean producing = mLastCouldRun;
        mProjectionAge++;
        // While the reactor does not produce, IC2's fuel rods return before the heat pass (produceEnergy() is false),
        // so
        // the prediction has nothing new to measure: the store only bleeds down, and a locked component cannot become
        // doomed without a heat pulse. Keep the previous result and only re-measure on the slow clock below.
        if (!shapeChanged && !producing && mCyclesToMeltdown < 0 && mProjectionAge < IDLE_PREDICTION_REFRESH_CYCLES) {
            return;
        }
        boolean projectAhead = shapeChanged || mProjectionAge >= STABILITY_REFIT_CYCLES
            || (mCyclesToMeltdown >= 0 && mCyclesToMeltdown <= STABILITY_URGENT_CYCLES);
        predictFuture(projectAhead);
        if (projectAhead) {
            mProjectionAge = 0;
            mShapeSignature = shape;
            mProjectionFitted = true;
        } else if (producing && mCyclesToMeltdown > 0) {
            // Measured on an earlier producing cycle: keep the readout counting down instead of freezing it between
            // re-fits. Not while the reactor is off - there the heat only bleeds down, so a countdown would be a lie.
            mCyclesToMeltdown--;
        }
    }

    /**
     * One prediction pass over every page.
     * <p>
     * The <b>first</b> simulated cycle is always run: it is what the locked-component soft stop reads. The
     * extrapolation after it replays the same heat pass on the same copies until the page stops heating up or crosses
     * the ceiling, which is the GUI/Waila "cycles to meltdown" number and nothing else.
     *
     * @param projectAhead false to stop after the single cycle the reactor's logic needs
     */
    private void predictFuture(boolean projectAhead) {
        mNextCycleDestroyed.clear();
        mNextCycleDoomed = false;
        boolean stable = true;
        int cyclesToMeltdown = -1;

        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch == null) continue;
            for (int page = 0; page < hatch.getPageCount(); page++) {
                // A page without items can neither add nor redistribute heat, so it cannot start exploding.
                if (hatch.isPageEmpty(page)) continue;
                ItemStack[] snapshot = snapshotPage(hatch, page);
                int heat = mHeat.getPageHeat(hatch, page);
                int platingBonus = mHeat.collectPlatingBonus(snapshot);
                int limit = mHeat.getMaxHeatWithBonus(platingBonus);

                mReactorContext.bindSimulation(snapshot, heat, platingBonus);
                processChambers(true);
                int nextHeat = mReactorContext.getSimulatedHeat();

                // Locked components the next heat pass would destroy entirely (a coolant cell that cannot absorb the
                // next heat pulse); converted items (depleted fuel rods) are fine.
                int baseSlot = page * MTReactorAccessHatch.SLOTS_PER_PAGE;
                for (int localSlot = 0; localSlot < MTReactorAccessHatch.SLOTS_PER_PAGE; localSlot++) {
                    int slot = baseSlot + localSlot;
                    if (!hatch.isSlotLocked(slot)) continue;
                    ItemStack original = hatch.getSlotStack(slot);
                    if (original != null && snapshot[localSlot] == null) {
                        mNextCycleDestroyed.add(new DoomedSlot(key(hatch), page, localSlot));
                        mNextCycleDoomed = true;
                    }
                }

                if (!projectAhead) continue;

                // Extrapolate the same heat pass until the page stops heating up or crosses the ceiling.
                int projected = nextHeat;
                int cycle = 1;
                if (projected < limit) {
                    for (cycle = 2; cycle <= STABILITY_PREDICTION_CYCLES; cycle++) {
                        mReactorContext.bindSimulation(snapshot, projected, platingBonus);
                        processChambers(true);
                        int stepped = mReactorContext.getSimulatedHeat();
                        if (stepped <= projected) {
                            // Heating stopped: the page found its own equilibrium below the ceiling.
                            cycle = -1;
                            break;
                        }
                        projected = stepped;
                        if (projected >= limit) break;
                    }
                }
                if (projected >= limit && cycle > 0) {
                    stable = false;
                    if (cyclesToMeltdown < 0 || cycle < cyclesToMeltdown) {
                        cyclesToMeltdown = Math.min(cycle, STABILITY_PREDICTION_CYCLES);
                    }
                }
            }
        }
        if (projectAhead) {
            mReactorStable = stable;
            mCyclesToMeltdown = cyclesToMeltdown;
        }
    }

    /**
     * Fingerprint of the reactor <b>layout</b>: which component sits in which slot plus the lock states, with the
     * per-cycle wear left out on purpose. It decides when the projection is re-measured immediately instead of on the
     * throttle's clock, so it must stay stable between component changes - a fuel rod's wear changes every cycle, and a
     * coolant cell's heat is even painted into {@code ItemStack#getItemDamage()} in 1% steps.
     */
    private int computeShapeSignature() {
        int signature = 1;
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch == null) continue;
            // Lock state / thresholds: a lock change must also refresh the destruction prediction.
            for (byte state : hatch.getSlotStateArray()) {
                signature = 31 * signature + state;
            }
            for (int page = 0; page < hatch.getPageCount(); page++) {
                for (int y = 0; y < MTReactorAccessHatch.PAGE_HEIGHT; y++) {
                    for (int x = 0; x < MTReactorAccessHatch.PAGE_WIDTH; x++) {
                        ItemStack stack = hatch.getReactorItem(page, x, y);
                        signature = 31 * signature + (stack == null ? 0 : System.identityHashCode(stack.getItem()));
                    }
                }
            }
        }
        return signature;
    }

    /** Copies one 9x6 page so the prediction cannot damage or deplete the real components. */
    private static ItemStack[] snapshotPage(MTReactorAccessHatch hatch, int page) {
        ItemStack[] snapshot = new ItemStack[MTReactorAccessHatch.SLOTS_PER_PAGE];
        for (int y = 0; y < MTReactorAccessHatch.PAGE_HEIGHT; y++) {
            for (int x = 0; x < MTReactorAccessHatch.PAGE_WIDTH; x++) {
                ItemStack stack = hatch.getReactorItem(page, x, y);
                snapshot[y * MTReactorAccessHatch.PAGE_WIDTH + x] = stack == null ? null : stack.copy();
            }
        }
        return snapshot;
    }

    // endregion

    // region Heat effects

    /**
     * IC2's heat effect logic, scaled to the hottest page's heat cap and heat effect modifier. The <b>world</b> effects
     * (igniting air, irradiating entities, evaporating water, igniting wood) run once per cycle on the hottest page's
     * power, not once per page - a per-page version would hit the same entity and air block once per over-heating page.
     * Meltdown itself is still decided per page ({@link #armCountdowns}).
     *
     * @param power heat ratio of the hottest page, clamped to at least 0
     */
    private void applyHeatEffects(float power, float hem) {
        if (power < 0.4F) return;
        IGregTechTileEntity base = getBaseMetaTileEntity();
        World world = base == null ? null : base.getWorld();
        if (world == null) return;
        Random random = world.rand;

        if (power >= 0.85F && random.nextFloat() <= 0.2F * hem) {
            int[] coord = getRandCoord(2);
            if (coord != null) {
                // Only ever ignite air: IC2's original overwrites every non-air block with fire or flowing lava (GT
                // casings became fire, stone lava), which eats the multiblock's casings and hatches. Air cannot break
                // the
                // structure: every position requires a specific non-air block, and ' ' positions do not care.
                if (world.getBlock(coord[0], coord[1], coord[2])
                    .isAir(world, coord[0], coord[1], coord[2])) {
                    world.setBlock(coord[0], coord[1], coord[2], Blocks.fire, 0, 7);
                }
            }
        }

        if (power >= 0.7F) {
            List<EntityLivingBase> entities = world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                AxisAlignedBB.getBoundingBox(
                    base.getXCoord() - 3,
                    base.getYCoord() - 3,
                    base.getZCoord() - 3,
                    base.getXCoord() + 4,
                    base.getYCoord() + 4,
                    base.getZCoord() + 4));
            for (Entity entity : entities) {
                entity.attackEntityFrom(IC2DamageSource.radiation, (int) (random.nextInt(4) * hem));
            }
        }

        if (power >= 0.5F && random.nextFloat() <= hem) {
            int[] coord = getRandCoord(2);
            if (coord != null && world.getBlock(coord[0], coord[1], coord[2])
                .getMaterial() == Material.water) {
                world.setBlockToAir(coord[0], coord[1], coord[2]);
            }
        }

        if (power >= 0.4F && random.nextFloat() <= hem) {
            int[] coord = getRandCoord(2);
            if (coord != null && world.getTileEntity(coord[0], coord[1], coord[2]) == null) {
                Material material = world.getBlock(coord[0], coord[1], coord[2])
                    .getMaterial();
                if (material == Material.wood || material == Material.leaves || material == Material.cloth) {
                    world.setBlock(coord[0], coord[1], coord[2], Blocks.fire, 0, 7);
                }
            }
        }
    }

    private int[] getRandCoord(int radius) {
        if (radius <= 0) return null;
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) return null;
        World world = base.getWorld();
        int[] coord = new int[3];
        coord[0] = base.getXCoord() + world.rand.nextInt(2 * radius + 1) - radius;
        coord[1] = base.getYCoord() + world.rand.nextInt(2 * radius + 1) - radius;
        coord[2] = base.getZCoord() + world.rand.nextInt(2 * radius + 1) - radius;
        if (coord[0] == base.getXCoord() && coord[1] == base.getYCoord() && coord[2] == base.getZCoord()) {
            return null;
        }
        return coord;
    }

    /**
     * IC2's {@code explode()}: power from the components' influence, all components destroyed, the multiblock removed.
     * The IC2 ray explosion is replaced by the Draconic Evolution style {@link MTExplosionDE}, see there for why.
     * Every page's heat is reset on purpose: the controller survives {@code explodeMultiblock()} for the rest of the
     * tick, so a hot store would be left on a dead machine.
     */
    private void explodeReactor(MTReactorAccessHatch explodedHatch, int explodedPage, float hem) {
        float boomPower = 10.0F;
        float boomMod = 1.0F;

        for (MTReactorAccessHatch hatch : mSortedHatches) {
            for (int page = 0; page < hatch.getPageCount(); page++) {
                for (int y = 0; y < MTReactorAccessHatch.PAGE_HEIGHT; y++) {
                    for (int x = 0; x < MTReactorAccessHatch.PAGE_WIDTH; x++) {
                        ItemStack stack = hatch.getReactorItem(page, x, y);
                        if (stack != null && stack.getItem() instanceof IReactorComponent component) {
                            float influence = component.influenceExplosion(mReactorContext, stack);
                            if (influence > 0.0F && influence < 1.0F) {
                                boomMod *= influence;
                            } else {
                                boomPower += influence;
                            }
                        }
                    }
                }
            }
            hatch.clearAllPages();
        }

        mHeat.clear();
        mReactorEUPerTick = 0;
        mReactorCycleTicks = CYCLE_TICKS;
        mReactorStable = false;
        boomPower *= hem * boomMod;

        IGregTechTileEntity base = getBaseMetaTileEntity();
        World world = base == null ? null : base.getWorld();
        int centerX = base == null ? 0 : base.getXCoord();
        int centerY = base == null ? 0 : base.getYCoord();
        int centerZ = base == null ? 0 : base.getZCoord();

        // Standard GT destruction first, so the controller and all regular hatches are removed cleanly.
        explodeMultiblock();
        for (MTReactorAccessHatch hatch : mReactorAccessHatches) {
            if (hatch == null) continue;
            IGregTechTileEntity hatchBase = hatch.getBaseMetaTileEntity();
            if (hatchBase != null && !hatchBase.isDead()) {
                hatchBase.doExplosion(GTValues.V[8]);
            }
        }
        if (world != null && !world.isRemote) {
            // IC2 clamps to protection/reactorExplosionPowerLimit (45);
            // Config.machines.reactor.REACTOR_IC2_EXPLOSION_POWER_LIMIT is
            // that
            // number here, mapped onto MTExplosionDE's Draconic Evolution scale, whose maximum is twice DE's own full
            // reactor (2 x 20 = 40).
            float ic2Limit = Math.max(1.0F, Config.machines.reactor.REACTOR_IC2_EXPLOSION_POWER_LIMIT);
            float dePower = Math.min(boomPower, ic2Limit) / ic2Limit
                * Config.machines.reactor.REACTOR_EXPLOSION_DE_POWER_LIMIT;
            MTProcessHandler.addProcess(new MTExplosionDE(world, centerX, centerY, centerZ, dePower));
        }
    }
    // endregion

    // region Fluid (wet) mode

    /**
     * IC2's fluid loop for one page: coolant takes the component heat emitted this tick, the rest goes back onto the
     * core as {@code overflow / 2}. Drain first, fill the same amount of hot coolant, refund if the output hatch cannot
     * take it - so fluid is never duplicated or deleted.
     *
     * @return the heat the core takes back, 0 when the coolant absorbed everything
     */
    private int releaseCoolantHeat() {
        int pending = mHeat.getPendingEmitHeat();
        // The flow buffer belongs to a single page tick, so it is cleared here whatever the outcome - but only after
        // the exchange below has been resolved, never before it.
        if (pending <= 0) {
            mHeat.resetCycleEmitHeat();
            return 0;
        }
        if (!mHeat.isFluidMode()) {
            // Dry mode: the buffered heat goes back to the core, like an IC2 reactor without a fluid loop.
            mHeat.resetCycleEmitHeat();
            return pending / 2;
        }
        // GT's own accessor for the IC2 fluid, to stay in step with the pack. The cold coolant uses the hatch's own
        // accessor (null-guarded, matches its filter); GTModHandler.getIC2Coolant falls back to water without IC2, and
        // this loop must never drain water as coolant.
        Fluid coolant = MTReactorCoolantInputHatch.getCoolantFluid();
        FluidStack hotStack = GTModHandler.getHotCoolant(1);
        Fluid hotCoolant = hotStack == null ? null : hotStack.getFluid();
        if (coolant == null || hotCoolant == null) {
            mHeat.resetCycleEmitHeat();
            return pending / 2;
        }
        long needed = MTReactorHeatSystem.coolantForHeat(pending);
        if (needed > Integer.MAX_VALUE) needed = Integer.MAX_VALUE;

        long available = 0;
        for (MTReactorCoolantInputHatch hatch : mReactorCoolantInputs) {
            if (hatch == null) continue;
            available += hatch.getCoolantAmount(coolant);
        }
        long free = 0;
        for (MTReactorCoolantOutputProxy hatch : mReactorCoolantOutputs) {
            free += hatch.getFreeSpace();
        }
        long taken = Math.min(needed, Math.min(available, free));
        if (taken <= 0) {
            // No coolant to take or nowhere for the hot coolant to go: nothing is drained at all.
            mHeat.resetCycleEmitHeat();
            return pending / 2;
        }

        long drained = 0;
        for (MTReactorCoolantInputHatch hatch : mReactorCoolantInputs) {
            if (hatch == null || drained >= taken) continue;
            drained += hatch.drainCoolant(coolant, (int) Math.min(taken - drained, Integer.MAX_VALUE));
        }
        if (drained <= 0) {
            mHeat.resetCycleEmitHeat();
            return pending / 2;
        }
        long filled = 0;
        for (MTReactorCoolantOutputProxy hatch : mReactorCoolantOutputs) {
            if (filled >= drained) break;
            filled += hatch.fill(hotCoolant, (int) Math.min(drained - filled, Integer.MAX_VALUE));
        }
        if (filled < drained) {
            // The hot coolant had nowhere to go: put the drained coolant back so nothing is destroyed. Best effort - a
            // full input hatch cannot take everything back, and that leftover paid for the heat actually exchanged.
            refundCoolant(coolant, drained - filled);
        }
        if (filled <= 0) {
            mHeat.resetCycleEmitHeat();
            return pending / 2;
        }
        // mB of coolant exchanged: with COOLANT_PER_BUFFER_UNIT == 1 that is also the buffered-heat unit count. If that
        // constant ever moves off 1, this call has to pass filled / COOLANT_PER_BUFFER_UNIT instead.
        MTReactorHeatSystem.CoolantExchange exchange = mHeat.coolByCoolant(filled);
        mHeat.resetCycleEmitHeat();
        return exchange.overflow;
    }

    private void refundCoolant(Fluid coolant, long amount) {
        long left = amount;
        for (MTReactorCoolantInputHatch hatch : mReactorCoolantInputs) {
            if (hatch == null || left <= 0) continue;
            left -= hatch.refundCoolant(coolant, (int) Math.min(left, Integer.MAX_VALUE));
        }
    }

    /** Fluid (wet) mode state, shown in the GUI. */
    public boolean isFluidMode() {
        return mHeat.isFluidMode();
    }

    /** Toggles the fluid mode; called by the controller's screwdriver handling and by the GUI. */
    public void setFluidMode(boolean value) {
        if (mHeat.isFluidMode() == value) return;
        mHeat.setFluidMode(value);
        // Switching the cooling model invalidates a running countdown: give the player the full grace period back.
        mHeat.resetCountdown();
        markDirty();
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) checkStructure(true, base);
    }

    /**
     * Screwdriver on the controller toggles the fluid (wet) mode. Like every manual interaction it also cancels a
     * running meltdown countdown: the machine is a machine, not a trap that keeps ticking while the player works on it.
     */
    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || !base.isServerSide()) return;
        setFluidMode(!mHeat.isFluidMode());
        GTUtility.sendChatTrans(
            aPlayer,
            mHeat.isFluidMode() ? "machine.mtreactor.fluidmode.on" : "machine.mtreactor.fluidmode.off");
    }

    // endregion

    // region NBT / info

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        mHeat.saveNBTData(aNBT);
        aNBT.setBoolean("mtReactorStable", mReactorStable);
        aNBT.setBoolean("mtReactorAutoMatch", mAutoMatchTarget);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        super.loadNBTData(aNBT);
        // The tick counter is not persisted and restarts around here, so the store is told which tick the restored
        // countdowns anchor onto before it reads them.
        IGregTechTileEntity base = getBaseMetaTileEntity();
        mHeat.setLoadClock(base == null ? 0L : base.getTimer());
        mHeat.loadNBTData(aNBT);
        // "mtReactorPageHeat" (old global-page-order int[]) and "mtReactorPageMaxHeat" from older saves are ignored:
        // pages are anchored on hatch coordinates now, and the ceiling always comes from the control hatch.
        if (aNBT.hasKey("mtReactorStable")) {
            mReactorStable = aNBT.getBoolean("mtReactorStable");
        }
        // Default on for existing/new machines unless explicitly disabled.
        mAutoMatchTarget = !aNBT.hasKey("mtReactorAutoMatch") || aNBT.getBoolean("mtReactorAutoMatch");
        // The hatch may not be resolved yet at this point; the first onPostTick re-reads the capacity and rescales, and
        // the first material cycle re-measures the prediction (which was not persisted).
        mProjectionFitted = false;
        mHatchesDirty = true;
    }

    @Override
    public String[] getInfoData() {
        String[] base = super.getInfoData();
        String[] extra = new String[] {
            StatCollector
                .translateToLocalFormatted("machine.mtreactor.waila.access_hatches", getReactorAccessHatchCountInt()),
            StatCollector.translateToLocalFormatted("machine.mtreactor.waila.components", getReactorComponentCount()),
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.heat",
                getHottestPageHeat(),
                getHottestPageMaxHeat()),
            StatCollector
                .translateToLocalFormatted("machine.mtreactor.waila.heat_percent", getHottestPageHeatPercent()),
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.stable",
                StatCollector.translateToLocal(
                    mReactorStable ? "machine.mtreactor.waila.stable.yes" : "machine.mtreactor.waila.stable.no")),
            StatCollector.translateToLocalFormatted("machine.mtreactor.waila.output", mReactorEUPerTick),
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.fluidmode",
                StatCollector.translateToLocal(
                    mHeat.isFluidMode() ? "machine.mtreactor.waila.fluidmode.on"
                        : "machine.mtreactor.waila.fluidmode.off")),
            StatCollector
                .translateToLocalFormatted("machine.mtreactor.waila.cooling", mHeat.getPassiveCoolingPerSecond()) };
        String[] result = Arrays.copyOf(base, base.length + extra.length);
        System.arraycopy(extra, 0, result, base.length, extra.length);
        return result;
    }

    // region GUI / Waila getters

    public int getReactorAccessHatchCountInt() {
        return mReactorAccessHatches.size();
    }

    /** Occupied reactor slots across every page, from the per-tick slot scan. */
    public int getReactorComponentCount() {
        refreshSlotScan();
        return mScanComponentCount;
    }

    public int getHottestPageHeat() {
        return mHeat.getHottestHeat();
    }

    /**
     * Heat ceiling shown in the GUI/Waila/scanner, read live from the heat control hatch instead of cached, so
     * installing, upgrading or losing the hatch is visible immediately rather than after the next reactor cycle (an
     * empty or switched-off reactor never runs one).
     */
    public int getHottestPageMaxHeat() {
        return mHeat.getHottestMaxHeat();
    }

    public int getHottestPageHeatPercent() {
        return mHeat.getHottestHeatPercent();
    }

    public boolean isReactorStable() {
        return mReactorStable;
    }

    /** Cycles the prediction says the hottest page can run before the meltdown; -1 when stable. */
    public int getCyclesToMeltdown() {
        return mCyclesToMeltdown;
    }

    public boolean isMeltdownCountdownActive() {
        return mHeat.isCountdownActive();
    }

    /** Seconds left before the page detonates, rounded up; 0 while nothing counts down. */
    public int getMeltdownCountdownSeconds() {
        return (mHeat.getCountdownTicks() + 19) / 20;
    }

    public float getMeltdownCountdownProgress() {
        return mHeat.getCountdownProgress();
    }

    public long getRatedEUPerTick() {
        return mReactorEUPerTick;
    }

    public long getPassiveCoolingPerSecond() {
        return mHeat.getPassiveCoolingPerSecond();
    }

    /**
     * Component heat the fluid loop has buffered but not carried away yet, in the units one mB of coolant absorbs;
     * shown by the GUI so a fluid-mode reactor whose coolant ran dry is visible before that heat returns to the core.
     */
    public int getPendingCoolantHeat() {
        return mHeat.getPendingEmitHeat();
    }

    /** Heat percentage of every page, for the GUI heat map; ordered hatch by hatch, page by page. */
    public int[] getPageHeatPercents() {
        int max = getHottestPageMaxHeat();
        int[] result = new int[getTotalPageCount()];
        int index = 0;
        for (MTReactorAccessHatch hatch : getSortedReactorHatches()) {
            for (int page = 0; page < hatch.getPageCount() && index < result.length; page++, index++) {
                result[index] = (int) Math.round(mHeat.getPageHeat(hatch, page) * 100.0D / max);
            }
        }
        return result;
    }

    private int getTotalPageCount() {
        int pages = 0;
        for (MTReactorAccessHatch hatch : mSortedHatches) {
            if (hatch != null) pages += hatch.getPageCount();
        }
        return Math.min(pages, MTReactorHeatSystem.MAX_PAGES);
    }
    // endregion

    // region Waila

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        tag.setBoolean("incompleteStructure", (getErrorDisplayID() & 64) != 0);
        tag.setInteger("mtReactorHatches", getReactorAccessHatchCountInt());
        tag.setInteger("mtReactorComponents", getReactorComponentCount());
        tag.setInteger("mtReactorHeat", getHottestPageHeat());
        tag.setInteger("mtReactorMaxHeat", getHottestPageMaxHeat());
        tag.setInteger("mtReactorHeatPercent", getHottestPageHeatPercent());
        tag.setBoolean("mtReactorStable", mReactorStable);
        tag.setInteger("mtReactorCyclesToMeltdown", mCyclesToMeltdown);
        tag.setInteger("mtReactorCountdownSeconds", getMeltdownCountdownSeconds());
        tag.setLong("mtReactorOutput", mReactorEUPerTick);
        tag.setBoolean("mtReactorFluidMode", mHeat.isFluidMode());
        tag.setInteger("mtReactorPendingHeat", getPendingCoolantHeat());
        tag.setBoolean("mtReactorMissingLocked", hasMissingLockedComponents());
        tag.setBoolean("mtReactorLowLocked", hasLowOrDoomedLockedComponents());
    }

    @Override
    public void getWailaBody(ItemStack itemStack, List<String> currentTip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        NBTTagCompound tag = accessor.getNBTData();
        if (tag.getBoolean("incompleteStructure")) {
            currentTip.add(
                EnumChatFormatting.RED + StatCollector.translateToLocal("machine.mtreactor.waila.incomplete")
                    + EnumChatFormatting.RESET);
            return;
        }

        currentTip.add(
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.access_hatches",
                tag.getInteger("mtReactorHatches")));
        currentTip.add(
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.components",
                tag.getInteger("mtReactorComponents")));
        currentTip.add(
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.heat",
                tag.getInteger("mtReactorHeat"),
                tag.getInteger("mtReactorMaxHeat")));
        currentTip.add(
            StatCollector.translateToLocalFormatted(
                "machine.mtreactor.waila.heat_percent",
                tag.getInteger("mtReactorHeatPercent")));
        boolean stable = tag.getBoolean("mtReactorStable");
        currentTip.add(
            (stable ? EnumChatFormatting.GREEN : EnumChatFormatting.RED)
                + StatCollector.translateToLocalFormatted(
                    "machine.mtreactor.waila.stable",
                    StatCollector.translateToLocal(
                        stable ? "machine.mtreactor.waila.stable.yes" : "machine.mtreactor.waila.stable.no"))
                + EnumChatFormatting.RESET);
        int countdown = tag.getInteger("mtReactorCountdownSeconds");
        if (countdown > 0) {
            currentTip.add(
                EnumChatFormatting.DARK_RED
                    + StatCollector.translateToLocalFormatted("machine.mtreactor.waila.meltdown", countdown)
                    + EnumChatFormatting.RESET);
        } else if (!stable) {
            currentTip.add(
                EnumChatFormatting.RED + StatCollector.translateToLocalFormatted(
                    "machine.mtreactor.waila.cycles",
                    tag.getInteger("mtReactorCyclesToMeltdown")) + EnumChatFormatting.RESET);
        }
        currentTip.add(
            StatCollector.translateToLocalFormatted("machine.mtreactor.waila.output", tag.getLong("mtReactorOutput")));
        if (tag.getBoolean("mtReactorFluidMode")) {
            currentTip.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocal("machine.mtreactor.waila.fluidmode.on")
                    + EnumChatFormatting.RESET);
            // The same line the GUI shows, so a wet reactor whose coolant ran dry is visible from outside the machine.
            currentTip.add(
                StatCollector.translateToLocalFormatted(
                    "machine.mtreactor.gui.pending_heat",
                    tag.getInteger("mtReactorPendingHeat")));
        }

        if (tag.getBoolean("mtReactorMissingLocked")) {
            currentTip.add(
                EnumChatFormatting.RED
                    + StatCollector.translateToLocal("machine.mtreactor.structure.error.missing_locked_component")
                    + EnumChatFormatting.RESET);
        } else if (tag.getBoolean("mtReactorLowLocked")) {
            currentTip.add(
                EnumChatFormatting.RED + StatCollector.translateToLocal("machine.mtreactor.gui.component_low")
                    + EnumChatFormatting.RESET);
        }
    }
    // endregion

    // region Tooltip / texture

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("machine.mtreactor.machinetype"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.desc"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.flavour"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.core.header"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.core.cycle"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.core.heat"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.core.meltdown"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.power.header"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.power.output"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.details"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.details.fluidmode"))
            .addInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.details.hint"));
        addReactorStructureInfo(tt);
        tt.addStructureInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.structure.access"))
            .addStructureInfo(StatCollector.translateToLocal("machine.mtreactor.tooltip.structure.heat"))
            .toolTipFinisher();
        return tt;
    }

    void addReactorStructureInfo(MultiblockTooltipBuilder tt) {
        String tower = StatCollector.translateToLocal("machine.mtreactor.structure.tower");
        String front = StatCollector.translateToLocal("machine.mtreactor.structure.front");
        tt.beginStructureBlock(25, 15, 15, true)
            .addController(StatCollector.translateToLocal("machine.mtreactor.structure.controller"))
            .addOtherStructurePart(StatCollector.translateToLocal("machine.mtreactor.accesshatch.name"), tower, 1)
            .addInputHatch("0+", tower, 1)
            .addOtherStructurePart(StatCollector.translateToLocal("machine.mtreactor.coolantinput.name"), tower, 1)
            .addDynamoHatch("1+", StatCollector.translateToLocal("machine.mtreactor.structure.rear"), 2)
            .addOtherStructurePart(StatCollector.translateToLocal("machine.mtreactor.heathatch.name"), front, 3)
            .addInputBus("0+", front, 3)
            .addOutputBus("0+", front, 3)
            .addOtherStructurePart(StatCollector.translateToLocal("machine.mtreactor.coolantoutput.name"), front, 3);
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        if (side != facing) {
            return new ITexture[] { TextureFactory
                .of(Casings.AssemblerMachineCasing.getBlock(), Casings.AssemblerMachineCasing.getBlockMeta()) };
        }

        // The controller face is GoodGenerator's neutron activator art - idle or running, each with its glow layer on
        // top - drawn over the existing casing. Only the overlay is taken from that machine: its base layer would bring
        // a casing texture of its own (it draws its face over its own casing id).
        IIconContainer face = aActive ? FACE_NEUTRON_ACTIVATOR_ON : FACE_NEUTRON_ACTIVATOR_OFF;
        IIconContainer glow = aActive ? FACE_NEUTRON_ACTIVATOR_ON_GLOW : FACE_NEUTRON_ACTIVATOR_OFF_GLOW;
        return new ITexture[] {
            TextureFactory.of(Casings.AssemblyLineCasing.getBlock(), Casings.AssemblyLineCasing.getBlockMeta()),
            TextureFactory.builder()
                .addIcon(face)
                .extFacing()
                .build(),
            TextureFactory.builder()
                .addIcon(glow)
                .extFacing()
                .glow()
                .build() };
    }
    // endregion

    // region IC2 reactor adapter

    /**
     * Per-page {@link IReactor} implementation: only the currently bound page is visible to reactor components, which
     * keeps every page an independent 9x6 reactor grid.
     */
    private final class ReactorContext implements IReactor {

        private MTReactorAccessHatch hatch;
        private int page;
        private int maxHeat = MTReactorHeatHatch.DEFAULT_HEAT_CAPACITY;
        private float hem = 1.0F;
        private float pageOutput = 0.0F;
        /** Simulation mode: everything is redirected to the snapshot below, never to the real reactor. */
        private boolean simulating;
        private ItemStack[] simulatedItems;
        private int simulatedHeat;
        private int simulatedBonus;

        void bind(MTReactorAccessHatch hatch, int page) {
            this.hatch = hatch;
            this.page = page;
            this.maxHeat = mHeat.getPageMaxHeat(hatch, page);
            this.hem = 1.0F;
            this.pageOutput = 0.0F;
            this.simulating = false;
            this.simulatedItems = null;
            this.simulatedHeat = 0;
            this.simulatedBonus = 0;
        }

        /**
         * Binds a page snapshot for the prediction. The plating bonus is passed up front (the prediction reads it from
         * the snapshot), so the ceiling is already correct while the heat pass runs.
         */
        void bindSimulation(ItemStack[] items, int heat, int platingBonus) {
            this.hatch = null;
            this.page = -1;
            this.simulatedItems = items;
            this.simulatedHeat = heat;
            this.simulatedBonus = Math.max(0, platingBonus);
            this.maxHeat = mHeat.getMaxHeatWithBonus(simulatedBonus);
            this.hem = 1.0F;
            this.pageOutput = 0.0F;
            this.simulating = true;
        }

        int getSimulatedHeat() {
            return simulatedHeat;
        }

        @Override
        public ChunkCoordinates getPosition() {
            IGregTechTileEntity base = getBaseMetaTileEntity();
            return new ChunkCoordinates(base.getXCoord(), base.getYCoord(), base.getZCoord());
        }

        @Override
        public World getWorld() {
            return MTReactor.this.getBaseMetaTileEntity()
                .getWorld();
        }

        @Override
        public int getHeat() {
            if (simulating) return simulatedHeat;
            if (hatch == null) return 0;
            return mHeat.getPageHeat(hatch, page);
        }

        @Override
        public void setHeat(int heat) {
            if (simulating) {
                simulatedHeat = heat;
            } else if (hatch != null) {
                mHeat.setPageHeat(hatch, page, heat);
            }
        }

        @Override
        public int addHeat(int amount) {
            if (simulating) {
                simulatedHeat += amount;
                return simulatedHeat;
            }
            if (hatch == null) return 0;
            return mHeat.addPageHeat(hatch, page, amount);
        }

        @Override
        public int getMaxHeat() {
            return maxHeat;
        }

        @Override
        public void setMaxHeat(int newMaxHeat) {
            // Reactor plating may raise the ceiling (IC2 semantics), but the heat control hatch stays the main term and
            // the sum is clamped, so plating cannot turn the risk model off. Per page: one page's plating must not lift
            // another page's ceiling.
            if (simulating) {
                simulatedBonus = Math.max(simulatedBonus, newMaxHeat - mHeat.getCapacity());
                maxHeat = mHeat.getMaxHeatWithBonus(simulatedBonus);
            } else if (hatch != null) {
                mHeat.setPageMaxHeat(hatch, page, newMaxHeat - mHeat.getCapacity());
                maxHeat = mHeat.getPageMaxHeat(hatch, page);
            }
        }

        @Override
        public void addEmitHeat(int heat) {
            // Component heat that goes into the coolant loop instead of the core.
            mHeat.addEmitHeat(heat);
        }

        @Override
        public float getHeatEffectModifier() {
            return hem;
        }

        @Override
        public void setHeatEffectModifier(float newHem) {
            this.hem = newHem;
        }

        @Override
        public float getReactorEnergyOutput() {
            return pageOutput;
        }

        @Override
        public double getReactorEUEnergyOutput() {
            return pageOutput * getEuPerOutput();
        }

        @Override
        public float addOutput(float energy) {
            return pageOutput += energy;
        }

        @Override
        public ItemStack getItemAt(int x, int y) {
            if (x < 0 || x >= MTReactorAccessHatch.PAGE_WIDTH || y < 0 || y >= MTReactorAccessHatch.PAGE_HEIGHT) {
                return null;
            }
            if (simulating) {
                return simulatedItems[y * MTReactorAccessHatch.PAGE_WIDTH + x];
            }
            return hatch.getReactorItem(page, x, y);
        }

        @Override
        public void setItemAt(int x, int y, ItemStack item) {
            if (x < 0 || x >= MTReactorAccessHatch.PAGE_WIDTH || y < 0 || y >= MTReactorAccessHatch.PAGE_HEIGHT) {
                return;
            }
            if (simulating) {
                simulatedItems[y * MTReactorAccessHatch.PAGE_WIDTH + x] = item;
                return;
            }
            hatch.setReactorItem(page, x, y, item);
        }

        @Override
        public void explode() {
            if (!simulating && hatch != null) {
                explodeReactor(hatch, page, hem);
            }
        }

        @Override
        public int getTickRate() {
            return CYCLE_TICKS;
        }

        @Override
        public boolean produceEnergy() {
            // The prediction always assumes the reactor is running, so switching the machine off does not make the
            // stability check meaningless: it shows whether the current layout would explode once enabled.
            if (simulating) return true;
            return mLastCouldRun;
        }

        @Override
        public void setRedstoneSignal(boolean redstone) {
            // The GT controller's power switch is the redstone equivalent.
        }

        @Override
        public boolean isFluidCooled() {
            return mHeat.isFluidMode();
        }
    }
    // endregion

    // region Template support

    /**
     * Thin wrapper over the hot coolant output hatch. The reactor only ever needs its free space and its fill path, so
     * keeping the two together avoids repeating the capacity arithmetic in every place that touches the loop.
     */
    private static final class MTReactorCoolantOutputProxy {

        private final MTReactorHotCoolantOutputHatch hatch;

        MTReactorCoolantOutputProxy(MTReactorHotCoolantOutputHatch hatch, int aBaseCasingIndex) {
            this.hatch = hatch;
            hatch.updateTexture(aBaseCasingIndex);
        }

        long getFreeSpace() {
            return Math.max(0L, (long) hatch.getCapacity() - hatch.getFluidAmount());
        }

        long fill(Fluid fluid, int amount) {
            if (fluid == null || amount <= 0) return 0;
            return hatch.fill(new FluidStack(fluid, amount), true);
        }
    }

    /** One locked slot the next heat pass is predicted to destroy. */
    private static final class DoomedSlot {

        final ChunkCoordinates owner;
        final int page;
        final int localSlot;

        DoomedSlot(ChunkCoordinates owner, int page, int localSlot) {
            this.owner = owner;
            this.page = page;
            this.localSlot = localSlot;
        }
    }

    /** Output the current IC2 cycle has accumulated so far, published by {@link #finishCycle()}. */
    private float mPendingOutput = 0.0F;
    /** Heat effect modifier of the hottest page, used by the aggregated world heat effects. */
    private float mHottestHem = 1.0F;
    /** Prediction for the GUI/Waila: true when no page is heading for a meltdown. */
    private boolean mReactorStable = true;
    // endregion
}
