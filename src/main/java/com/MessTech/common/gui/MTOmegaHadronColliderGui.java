package com.MessTech.common.gui;

import static com.MessTech.common.machine.MTOmegaHadronCollider.MAX_PARALLEL;
import static com.MessTech.common.machine.MTOmegaHadronCollider.THREADS;
import static com.MessTech.common.machine.omega.OmegaAccelerator.MAX_CYCLES;
import static com.MessTech.common.machine.omega.OmegaAccelerator.MAX_TARGET_EV;
import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import net.minecraft.util.EnumChatFormatting;

import com.MessTech.common.gui.base.MTMultiThreadMachineGui;
import com.MessTech.common.machine.MTOmegaHadronCollider;
import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.UITexture;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.DoubleSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.value.sync.SyncHandler;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ProgressWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import cpw.mods.fml.relauncher.Side;
import gregtech.api.enums.Materials;
import gregtech.api.enums.Mods;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.modularui2.GTGuis;
import gtnhlanth.common.beamline.Particle;

/** The accelerator and four beam crafters share a terminal but have independent controls. */
public final class MTOmegaHadronColliderGui extends MTMultiThreadMachineGui<MTOmegaHadronCollider> {

    private static final String GUI = "machine.omega.gui.";
    private static final String LHC = "GT5U.gui.text.LHC.";
    private static final String[] MODULES = { "CMS", "ATLAS", "ALICE", "LHCb" };

    public MTOmegaHadronColliderGui(MTOmegaHadronCollider multiblock) {
        super(multiblock);
    }

    private static <S extends SyncHandler<?>> S bind(PanelSyncManager sync, String name, S value) {
        sync.syncValue(name, value);
        return value;
    }

    @Override
    protected IWidget createThreadStatusWidget(PanelSyncManager sync) {
        LongSyncValue energy = bind(
            sync,
            "omegaEnergy",
            new LongSyncValue(
                () -> Math.round(
                    multiblock.getAccelerator()
                        .energyKeV() * 1000D)));
        IntSyncValue rate = bind(
            sync,
            "omegaRate",
            new IntSyncValue(
                () -> multiblock.getAccelerator()
                    .rate()));
        IntSyncValue cycle = bind(
            sync,
            "omegaCycle",
            new IntSyncValue(
                () -> multiblock.getAccelerator()
                    .cycle()));
        // Report the scheduled cycle, including initial capture before a stored beam exists.
        IntSyncValue stage = bind(sync, "omegaStage", new IntSyncValue(() -> {
            var step = multiblock.getAccelerator()
                .pendingStep();
            if (step == null || !multiblock.isAllowedToWork()) return 0;
            return step.collision() ? 2 : 1;
        }));
        StringSyncValue failure = bind(sync, "omegaFailure", new StringSyncValue(multiblock::getBeamFailureKey));
        Flow column = Flow.column()
            .fullWidth()
            .coverChildrenHeight()
            .collapseDisabledChild()
            .childPadding(1)
            .child(terminalLine(IKey.dynamic(() -> {
                String state = switch (stage.getIntValue()) {
                    case 1 -> "acceleratormode";
                    case 2 -> "collidermode";
                    default -> "off";
                };
                return EnumChatFormatting.AQUA + translateToLocal(LHC + state)
                    + EnumChatFormatting.WHITE
                    + "  "
                    + translateToLocal(LHC + "completedcycles")
                    + " "
                    + cycle.getIntValue();
            })))
            .child(
                terminalLine(
                    IKey.dynamic(
                        () -> EnumChatFormatting.WHITE
                            + translateToLocalFormatted(LHC + "beamenergykeV", formatNumber(energy.getLongValue()))))
                                .setEnabledIf(w -> energy.getLongValue() > 0))
            .child(
                terminalLine(
                    IKey.dynamic(
                        () -> EnumChatFormatting.WHITE + translateToLocal(LHC + "beamrate")
                            + " "
                            + formatNumber(rate.getIntValue()))).setEnabledIf(w -> energy.getLongValue() > 0))
            .child(
                terminalLine(IKey.dynamic(() -> EnumChatFormatting.RED + translateToLocal(failure.getStringValue())))
                    .setEnabledIf(
                        w -> !failure.getStringValue()
                            .isEmpty()));
        for (int i = 0; i < THREADS; i++) {
            column.child(threadRow(sync, i));
        }
        return column;
    }

    private static TextWidget<?> terminalLine(IKey text) {
        return new TextWidget<>(text).fullWidth()
            .scale(0.7f);
    }

    private Flow threadRow(PanelSyncManager sync, int i) {
        BooleanSyncValue active = sync.findSyncHandler("threadActive" + i, BooleanSyncValue.class);
        DoubleSyncValue progress = sync.findSyncHandler("threadProgress" + i, DoubleSyncValue.class);
        IntSyncValue parallel = bind(
            sync,
            "omegaParallel" + i,
            new IntSyncValue(() -> multiblock.getThreadParallel(i)));
        BooleanSyncValue disabled = bind(
            sync,
            "omegaDisabled" + i,
            new BooleanSyncValue(() -> multiblock.getParallelLimit(i) == 0));
        BooleanSyncValue blocked = bind(
            sync,
            "omegaBlocked" + i,
            new BooleanSyncValue(() -> multiblock.isThreadAwaitingOutput(i)));
        StringSyncValue output = bind(
            sync,
            "omegaOutput" + i,
            new StringSyncValue(() -> multiblock.getThreadOutputText(i)));
        return Flow.row()
            .fullWidth()
            .coverChildrenHeight()
            .child(new TextWidget<>(IKey.dynamic(() -> {
                String prefix = "#" + (i + 1) + "  ";
                if (!active.getBoolValue()) {
                    return EnumChatFormatting.GRAY + prefix
                        + translateToLocal(disabled.getBoolValue() ? GUI + "disabled" : "GT5U.waila.machine.idle");
                }
                return EnumChatFormatting.AQUA + prefix
                    + parallel.getIntValue()
                    + "× "
                    + (blocked.getBoolValue()
                        ? EnumChatFormatting.RED + translateToLocal("machine.omega.awaiting_output")
                        : EnumChatFormatting.WHITE + output.getStringValue());
            })).width(118)
                .scale(0.7f))
            .child(
                new ProgressWidget().value(progress)
                    .texture(GTGuiTextures.PROGRESSBAR_ARROW_STANDARD, 40)
                    .size(40, 10)
                    .tooltipBuilder(
                        t -> t.addLine(
                            IKey.dynamic(
                                () -> translateToLocalFormatted(
                                    GUI + "progress",
                                    (int) (progress.getDoubleValue() * 100)))))
                    .setEnabledIf(w -> active.getBoolValue()));
    }

    // Protected worker outputs and per-thread limits replace GT's single-recipe controls.
    @Override
    protected boolean shouldDisplayVoidExcess() {
        return false;
    }

    @Override
    protected boolean shouldDisplayBatchMode() {
        return false;
    }

    @Override
    protected boolean shouldDisplayRecipeLock() {
        return false;
    }

    @Override
    protected Flow createRightPanelGapRow(ModularPanel parent, PanelSyncManager sync) {
        IPanelHandler settings = sync.syncedPanel("omegaSettings", true, (s, h) -> settingsPanel(parent, s));
        IPanelHandler routes = sync.syncedPanel("omegaRouting", true, (s, h) -> routingPanel(parent, s));
        IPanelHandler particles = sync.syncedPanel("omegaParticles", true, (s, h) -> particlePanel(parent, s));
        return super.createRightPanelGapRow(parent, sync)
            .child(
                panelButton(
                    settings,
                    "settings",
                    UITexture.fullImage(Mods.GregTech.ID, "gui/overlay_button/machine_mode_lhc_accelerator")))
            .child(panelButton(routes, "routing", GTGuiTextures.OVERLAY_BUTTON_CYCLIC))
            .child(panelButton(particles, "particles", GTGuiTextures.OVERLAY_BUTTON_PARTICLE_PHOTON));
    }

    private static IWidget panelButton(IPanelHandler panel, String key, UITexture icon) {
        return new ButtonWidget<>().size(18)
            .overlay(icon)
            .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + key)))
            .onMousePressed(button -> {
                panel.togglePanel();
                return true;
            });
    }

    private static ModularPanel popup(ModularPanel parent, String name, String title, int height) {
        return GTGuis.createPopUpPanel(name, true, true)
            .relative(parent)
            .center()
            .size(232, height)
            .child(label(GUI + title, 8, 6, 198, 12).scale(0.9f));
    }

    private static TextWidget<?> label(String key, int x, int y, int width, int height) {
        return new TextWidget<>(IKey.lang(key)).pos(x, y)
            .size(width, height)
            .scale(0.75f);
    }

    private ModularPanel settingsPanel(ModularPanel parent, PanelSyncManager sync) {
        BooleanSyncValue enabled = bind(sync, "beam", new BooleanSyncValue(multiblock::isBeamEnabled));
        IntSyncValue boost = bind(sync, "boost", new IntSyncValue(multiblock::getBoostMode));
        sync.registerSyncedAction(
            "toggleBeam",
            Side.SERVER,
            p -> multiblock.setBeamEnabled(!multiblock.isBeamEnabled()));
        sync.registerSyncedAction(
            "boostNext",
            Side.SERVER,
            p -> multiblock.setBoostMode((multiblock.getBoostMode() + 1) % 3));
        LongSyncValue target = bind(
            sync,
            "target",
            new LongSyncValue(
                multiblock::getTargetEV,
                value -> {
                    if (!sync.isClient() && value >= 1 && value <= MAX_TARGET_EV) multiblock.setTargetEV(value);
                }).allowC2S());
        IntSyncValue cycles = bind(
            sync,
            "cycles",
            new IntSyncValue(
                multiblock::getTargetCycles,
                value -> {
                    if (!sync.isClient() && value >= 0 && value <= MAX_CYCLES) multiblock.setTargetCycles(value);
                }).allowC2S());
        ModularPanel panel = popup(parent, "omegaSettings", "settings", 194)
            .child(label(LHC + "targetbeamenergyeV", 8, 24, 97, 17))
            .child(
                new TextFieldWidget().numbersLong(1L, MAX_TARGET_EV)
                    .setTextAlignment(Alignment.CenterRight)
                    .value(target)
                    .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "energy.limit")))
                    .pos(108, 24)
                    .size(116, 17))
            .child(label(LHC + "maxaccelerationcycles", 8, 45, 154, 17))
            .child(
                new TextFieldWidget().numbersInt(0, MAX_CYCLES)
                    .setTextAlignment(Alignment.CenterRight)
                    .value(cycles)
                    .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "cycles.limit")))
                    .pos(165, 45)
                    .size(59, 17))
            .child(
                new ButtonWidget<>().pos(8, 66)
                    .size(68, 19)
                    .overlay(
                        IKey.dynamic(() -> translateToLocal(GUI + (enabled.getBoolValue() ? "off" : "on")))
                            .scale(0.75f))
                    .onMousePressed(button -> {
                        sync.callSyncedAction("toggleBeam", ignored -> {});
                        return true;
                    }))
            .child(
                new ButtonWidget<>().pos(79, 66)
                    .size(145, 19)
                    .overlay(
                        IKey.dynamic(() -> boostLabel(boost.getIntValue()))
                            .scale(0.72f))
                    .onMousePressed(button -> {
                        sync.callSyncedAction("boostNext", ignored -> {});
                        return true;
                    }))
            .child(label(GUI + "effect", 8, 87, 216, 19))
            .child(label(GUI + "parallel", 8, 108, 216, 11))
            .child(label(GUI + "parallel.help", 8, 167, 216, 20));
        for (int i = 0; i < THREADS; i++) {
            int thread = i;
            int x = 8 + (i % 2) * 112;
            int y = 122 + (i / 2) * 22;
            IntSyncValue limit = bind(
                sync,
                "limit" + i,
                new IntSyncValue(
                    () -> multiblock.getParallelLimit(thread),
                    value -> {
                        if (!sync.isClient() && value >= 0 && value <= MAX_PARALLEL)
                            multiblock.setParallelLimit(thread, value);
                    }).allowC2S());
            panel.child(
                new TextWidget<>("#" + (i + 1)).pos(x, y)
                    .size(24, 18))
                .child(
                    new TextFieldWidget().numbersInt(0, MAX_PARALLEL)
                        .setTextAlignment(Alignment.CENTER)
                        .value(limit)
                        .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "colors")))
                        .pos(x + 24, y)
                        .size(80, 18));
        }
        return panel;
    }

    private static String boostLabel(int boost) {
        if (boost == 0) return translateToLocal(LHC + "boostmode.none");
        Materials fluid = boost == 1 ? Materials.QuarkGluonPlasma : Materials.MagMatter;
        return translateToLocalFormatted(LHC + "boostmode.fluid", fluid.getLocalizedName());
    }

    private ModularPanel routingPanel(ModularPanel parent, PanelSyncManager sync) {
        BooleanSyncValue upgraded = bind(sync, "upgraded", new BooleanSyncValue(multiblock::hasAutoReturnUpgrade));
        ModularPanel panel = popup(parent, "omegaRouting", "routing", 151).child(
            new TextWidget<>(
                IKey.dynamic(() -> translateToLocal(GUI + (upgraded.getBoolValue() ? "route.help" : "upgrade"))))
                    .pos(8, 115)
                    .size(216, 29)
                    .scale(0.75f));
        for (int i = 0; i < MODULES.length; i++) {
            int y = 24 + i * 22;
            panel.child(
                new TextWidget<>(MODULES[i]).pos(8, y)
                    .size(42, 18)
                    .scale(0.85f));
            for (int j = 0; j < 2; j++) {
                // Looking out from the target, A (left, u=+5) follows B (right, u=-5) in the structure table.
                int lane = 2 * i + (1 - j);
                String action = "switch" + lane;
                String port = j == 0 ? "A  " : "B  ";
                BooleanSyncValue auto = bind(
                    sync,
                    "auto" + lane,
                    new BooleanSyncValue(() -> multiblock.isAutoReturn(lane)));
                sync.registerSyncedAction(
                    action,
                    Side.SERVER,
                    p -> {
                        if (multiblock.hasAutoReturnUpgrade())
                            multiblock.setAutoReturn(lane, !multiblock.isAutoReturn(lane));
                    });
                panel.child(
                    new ButtonWidget<>().pos(50 + j * 89, y)
                        .size(85, 18)
                        .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "ports")))
                        .overlay(IKey.dynamic(() -> {
                            boolean internal = upgraded.getBoolValue() && auto.getBoolValue();
                            return (internal ? EnumChatFormatting.DARK_AQUA : EnumChatFormatting.DARK_GRAY) + port
                                + translateToLocal(GUI + (internal ? "auto" : "export"));
                        })
                            .scale(0.75f))
                        .onMousePressed(button -> {
                            if (!upgraded.getBoolValue()) return false;
                            sync.callSyncedAction(action, ignored -> {});
                            return true;
                        }));
            }
        }
        return panel;
    }

    /** Only observe stock and outstanding recipe costs while this popup is open. */
    private ModularPanel particlePanel(ModularPanel parent, PanelSyncManager sync) {
        ListWidget<IWidget, ?> list = new ListWidget<>().pos(8, 37)
            .size(216, 150);
        for (Particle particle : Particle.VALUES) {
            int id = particle.getId();
            IntSyncValue stock = bind(sync, "stock" + id, new IntSyncValue(() -> multiblock.getParticleStock(id)));
            LongSyncValue demand = bind(sync, "demand" + id, new LongSyncValue(() -> multiblock.getParticleDemand(id)));
            list.child(
                Flow.row()
                    .size(208, 18)
                    .child(new IDrawable.DrawableWidget(particle.getTexture()).size(16))
                    .child(
                        new TextWidget<>(IKey.dynamic(particle::getLocalisedName)).size(70, 18)
                            .scale(0.68f))
                    .child(
                        new TextWidget<>(IKey.dynamic(() -> formatNumber(stock.getIntValue()))).size(56, 18)
                            .textAlign(Alignment.CenterRight)
                            .scale(0.68f))
                    .child(
                        new TextWidget<>(IKey.dynamic(() -> formatNumber(demand.getLongValue()))).size(66, 18)
                            .textAlign(Alignment.CenterRight)
                            .scale(0.68f)));
        }
        return popup(parent, "omegaParticles", "particles", 195).child(label(GUI + "species", 8, 22, 86, 12))
            .child(label(GUI + "stock", 94, 22, 56, 12).textAlign(Alignment.CenterRight))
            .child(
                label(GUI + "demand", 150, 22, 66, 12).textAlign(Alignment.CenterRight)
                    .tooltipBuilder(t -> t.addLine(IKey.lang(GUI + "demand.help"))))
            .child(list);
    }
}
