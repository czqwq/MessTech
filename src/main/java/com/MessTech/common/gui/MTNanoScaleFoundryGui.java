package com.MessTech.common.gui;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.MessTech.client.nanocoretalk.NanoCoreTalkPanel;
import com.MessTech.common.gui.base.MTMultiThreadMachineGui;
import com.MessTech.common.machine.MTNanoScaleFoundry;
import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.drawable.DynamicDrawable;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.DoubleSyncValue;
import com.cleanroommc.modularui.value.sync.FluidSlotSyncHandler;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.slot.FluidSlot;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;
import com.gtnewhorizons.modularui.common.fluid.FluidStackTank;

import cpw.mods.fml.relauncher.Side;
import gregtech.api.modularui2.GTWidgetThemes;

/**
 * Nano-Scale Foundry GUI: the shared multi-thread GUI base plus the Board Processor immersion tank.
 */
public class MTNanoScaleFoundryGui extends MTMultiThreadMachineGui<MTNanoScaleFoundry> {

    /** The Board Processor immersion tanks' slots, keyed by the 1-based tank type the machine numbers them with. */
    private final Map<Integer, FluidSlotSyncHandler> boardTankSyncHandlers = new HashMap<>();
    private final Map<Integer, DoubleSyncValue> boardImpuritySyncValues = new HashMap<>();
    private final Map<Integer, IntSyncValue> boardStatusSyncValues = new HashMap<>();

    public MTNanoScaleFoundryGui(MTNanoScaleFoundry multiblock) {
        super(multiblock);
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        Flow row = super.createLeftPanelGapRow(parent, syncManager);
        ButtonWidget<?> talk = new ButtonWidget<>().size(70, 18)
            .marginLeft(2)
            .overlay(
                IKey.lang("machine.nanocore.talk.title")
                    .scale(0.85f));
        // Keep the same button on both sides. Only the client constructs the unsynced panel.
        if (syncManager.isClient()) {
            IPanelHandler local = IPanelHandler.simple(parent, (main, player) -> NanoCoreTalkPanel.create(main), true);
            talk.onMousePressed(button -> {
                local.openPanel();
                return true;
            });
        }
        return row.child(talk);
    }

    @Override
    public void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        syncManager.syncValue("astralArray", new BooleanSyncValue(multiblock::isAstralArrayUnlocked));
        syncManager.syncValue("missingLock", new BooleanSyncValue(multiblock::hasMissingRecipeLock));
        syncManager.registerSyncedAction(
            "switchFoundryMode",
            Side.SERVER,
            ignored -> multiblock.setMachineMode(multiblock.nextMachineMode()));

        for (int type = 1; type <= multiblock.getBoardTankTypeCount(); type++) {
            final int tankType = type;
            FluidStackTank tank = new FluidStackTank(
                () -> multiblock.getBoardTankStoredFluid(tankType),
                ignored -> {},
                multiblock::getBoardTankCapacity);
            FluidSlotSyncHandler handler = new FluidSlotSyncHandler(tank).canFillSlot(false)
                .canDrainSlot(false)
                .controlsAmount(false);
            syncManager.syncValue("boardTank" + tankType, handler);
            boardTankSyncHandlers.put(tankType, handler);
            DoubleSyncValue impurity = new DoubleSyncValue(() -> multiblock.getBoardTankImpurityPercentage(tankType));
            syncManager.syncValue("boardImpurity" + tankType, impurity);
            boardImpuritySyncValues.put(tankType, impurity);
            IntSyncValue status = new IntSyncValue(() -> multiblock.getBoardTankStatus(tankType));
            syncManager.syncValue("boardStatus" + tankType, status);
            boardStatusSyncValues.put(tankType, status);
            syncManager.registerSyncedAction(
                "flushBoard" + tankType,
                Side.SERVER,
                ignored -> multiblock.requestBoardTankFlush(tankType));
        }
        syncManager.syncValue(
            "boardAutoFlush",
            new IntSyncValue(multiblock::getBoardAutoFlushPercentage, multiblock::setBoardAutoFlushPercentage)
                .allowC2S());

        int count = multiblock.getMaxThreadCount();
        for (int i = 0; i < count; i++) {
            final int index = i;
            syncManager
                .syncValue("threadProgressTime" + i, new IntSyncValue(() -> multiblock.getThreadProgressTime(index)));
            syncManager.syncValue(
                "threadMaxProgressTime" + i,
                new IntSyncValue(() -> multiblock.getThreadMaxProgressTime(index)));
            syncManager.syncValue("threadParallel" + i, new IntSyncValue(() -> multiblock.getThreadParallel(index)));
            syncManager.syncValue("threadEUt" + i, new LongSyncValue(() -> multiblock.getThreadEUt(index)));
            syncManager.syncValue("threadOutput" + i, new StringSyncValue(() -> multiblock.getThreadOutputText(index)));
            syncManager.syncValue(
                "threadAwaitingOutput" + i,
                new BooleanSyncValue(() -> multiblock.isThreadAwaitingOutput(index)));
        }
    }

    @Override
    protected IWidget createModeSwitchButton(PanelSyncManager syncManager) {
        BooleanSyncValue unlocked = syncManager.findSyncHandler("astralArray", BooleanSyncValue.class);
        IntSyncValue mode = syncManager.findSyncHandler("machineMode", IntSyncValue.class);
        // Keep the displayed mode unchanged until the server accepts the switch.
        return new ButtonWidget<>().size(18)
            .overlay(new DynamicDrawable(() -> getMachineModeIcon(mode.getIntValue())))
            .tooltipBuilder(this::createModeSwitchTooltip)
            .onMousePressed(button -> {
                syncManager.callSyncedAction("switchFoundryMode", ignored -> {});
                return true;
            })
            .setEnabledIf(w -> unlocked.getBoolValue());
    }

    @Override
    protected IWidget createThreadStatusWidget(PanelSyncManager syncManager) {
        IntSyncValue machineModeSync = syncManager.findSyncHandler("machineMode", IntSyncValue.class);
        BooleanSyncValue machineActive = syncManager.findSyncHandler("machineActive", BooleanSyncValue.class);

        Flow column = Flow.column()
            .fullWidth()
            .coverChildrenHeight()
            .collapseDisabledChild()
            .childPadding(3)
            .marginTop(2);

        BooleanSyncValue missingLock = syncManager.findSyncHandler("missingLock", BooleanSyncValue.class);
        column.child(
            new TextWidget<>(IKey.lang("machine.nanoscale.status.missing_lock")).fullWidth()
                .scale(0.7f)
                .setEnabledIf(w -> missingLock.getBoolValue()));

        // Mode 1 switches every thread off and runs one recipe on the machine's main thread: the per-thread rows are
        // hidden and this one line takes their place. The check is live - the mode button sits right next to them.
        column.child(
            new TextWidget<>(
                IKey.dynamic(
                    () -> EnumChatFormatting.GOLD
                        + StatCollector.translateToLocal("machine.nanoscale.status.mainthread")
                        + EnumChatFormatting.RESET)).fullWidth()
                            .scale(0.7f)
                            .setEnabledIf(w -> isMainThreadMode(machineModeSync) && machineActive.getBoolValue()));

        int count = multiblock.getThreadCount();
        for (int i = 0; i < count; i++) {
            StringSyncValue nameSync = syncManager.findSyncHandler("threadName" + i, StringSyncValue.class);
            BooleanSyncValue activeSync = syncManager.findSyncHandler("threadActive" + i, BooleanSyncValue.class);
            IntSyncValue progressTimeSync = syncManager.findSyncHandler("threadProgressTime" + i, IntSyncValue.class);
            IntSyncValue maxProgressTimeSync = syncManager
                .findSyncHandler("threadMaxProgressTime" + i, IntSyncValue.class);
            IntSyncValue parallelSync = syncManager.findSyncHandler("threadParallel" + i, IntSyncValue.class);
            LongSyncValue eutSync = syncManager.findSyncHandler("threadEUt" + i, LongSyncValue.class);
            StringSyncValue outputSync = syncManager.findSyncHandler("threadOutput" + i, StringSyncValue.class);
            if (nameSync == null || activeSync == null
                || progressTimeSync == null
                || maxProgressTimeSync == null
                || parallelSync == null
                || eutSync == null
                || outputSync == null) {
                continue;
            }
            column.child(
                createThreadStatusBlock(
                    i + 1,
                    nameSync,
                    activeSync,
                    progressTimeSync,
                    maxProgressTimeSync,
                    parallelSync,
                    eutSync,
                    outputSync,
                    syncManager.findSyncHandler("threadAwaitingOutput" + i, BooleanSyncValue.class),
                    syncManager.findSyncHandler("powerSwitch", BooleanSyncValue.class))
                        .setEnabledIf(w -> !isMainThreadMode(machineModeSync)));
        }

        return column;
    }

    /** True while the machine runs mode 1, i.e. while its threads are all off. */
    private static boolean isMainThreadMode(IntSyncValue machineModeSync) {
        return machineModeSync != null && machineModeSync.getValue() == MTNanoScaleFoundry.MODE_ONE_STEP_CIRCUIT_POOL;
    }

    @Override
    protected ParentWidget<?> createTerminalParentWidget(ModularPanel panel, PanelSyncManager syncManager) {
        // GT's terminal text layout on the left, the Board immersion tanks on the right (outside the text ListWidget,
        // so they are not clipped).
        return Flow.row()
            .size(getTerminalWidgetWidth(), getTerminalWidgetHeight())
            .padding(4)
            .childPadding(4)
            .widgetTheme(GTWidgetThemes.BACKGROUND_TERMINAL)
            .child(
                createTerminalTextWidget(syncManager, panel)
                    .size(getTerminalWidgetWidth() - 52, getTerminalWidgetHeight() - 8)
                    .collapseDisabledChild())
            .child(createBoardTankWidget(panel, syncManager));
    }

    private Flow createThreadStatusBlock(int displayIndex, StringSyncValue nameSync, BooleanSyncValue activeSync,
        IntSyncValue progressTimeSync, IntSyncValue maxProgressTimeSync, IntSyncValue parallelSync,
        LongSyncValue eutSync, StringSyncValue outputSync, BooleanSyncValue awaitingOutput,
        BooleanSyncValue powerSwitch) {
        return Flow.column()
            .fullWidth()
            .coverChildrenHeight()
            .collapseDisabledChild()
            .childPadding(1)
            .child(new TextWidget<>(IKey.dynamic(() -> {
                String name = MTNanoScaleFoundry.getLocalizedThreadName(nameSync.getStringValue());
                if (!activeSync.getBoolValue()) {
                    return EnumChatFormatting.GRAY + "#"
                        + displayIndex
                        + " "
                        + name
                        + ": "
                        + EnumChatFormatting.DARK_GRAY
                        + StatCollector.translateToLocal("GT5U.waila.machine.idle")
                        + EnumChatFormatting.RESET;
                }
                return EnumChatFormatting.AQUA + "#"
                    + displayIndex
                    + " "
                    + name
                    + EnumChatFormatting.RESET
                    + (awaitingOutput != null && awaitingOutput.getBoolValue()
                        ? " - " + StatCollector.translateToLocal("machine.nanoscale.task.output_blocked")
                        : powerSwitch != null && !powerSwitch.getBoolValue()
                            ? " - " + StatCollector.translateToLocal("machine.nanoscale.task.paused")
                            : "");
            })).fullWidth()
                .textAlign(Alignment.TopLeft)
                .scale(0.7f))
            .child(
                new TextWidget<>(
                    IKey.dynamic(
                        () -> EnumChatFormatting.WHITE + ""
                            + parallelSync.getValue()
                            + StatCollector.translateToLocal("machine.nanoscale.unit.parallel")
                            + " "
                            + EnumChatFormatting.RED
                            + eutSync.getValue()
                            + StatCollector.translateToLocal("machine.nanoscale.unit.eut"))).fullWidth()
                                .textAlign(Alignment.TopLeft)
                                .scale(0.7f)
                                .setEnabledIf(w -> activeSync.getBoolValue()))
            .child(new TextWidget<>(IKey.dynamic(() -> {
                if (!activeSync.getBoolValue()) return "";
                double current = progressTimeSync.getValue() / 20.0;
                double max = maxProgressTimeSync.getValue() / 20.0;
                double percent = max > 0 ? current / max * 100.0 : 0;
                return StatCollector.translateToLocalFormatted(
                    "GT5U.gui.text.progress_recipe",
                    String.format("%.2f", current),
                    String.format("%.2f", max),
                    String.format("%.0f", percent));
            })).fullWidth()
                .textAlign(Alignment.TopLeft)
                .scale(0.7f)
                .setEnabledIf(w -> activeSync.getBoolValue()))
            .child(
                new TextWidget<>(IKey.dynamic(outputSync::getStringValue)).fullWidth()
                    .textAlign(Alignment.TopLeft)
                    .scale(0.7f)
                    .setEnabledIf(
                        w -> activeSync.getBoolValue() && !outputSync.getStringValue()
                            .isEmpty()));
    }

    private IWidget createBoardTankWidget(ModularPanel parent, PanelSyncManager syncManager) {
        // Two slots per row, one row per immersion fluid (five since GT5U added UU-Matter), slot height shrunk so the
        // grid keeps the 72px footprint four tanks used to need.
        final int count = multiblock.getBoardTankTypeCount();
        final int rows = (count + 1) / 2;
        final int slotHeight = Math.max(18, 72 / Math.max(rows, 1));

        IPanelHandler settings = syncManager.syncedPanel(
            "nsfBoardSettings",
            true,
            (panelSync, handler) -> createBoardSettingsPanel(parent, syncManager));
        Flow grid = Flow.column()
            .size(40, getTerminalWidgetHeight() - 8)
            .child(
                new ButtonWidget<>().size(40, 14)
                    .overlay(IKey.lang("machine.nanoscale.board.settings"))
                    .onMousePressed(button -> {
                        settings.togglePanel();
                        return true;
                    }));
        for (int row = 0; row < rows; row++) {
            Flow line = Flow.row()
                .size(40, slotHeight)
                .childPadding(4);
            for (int col = 0; col < 2; col++) {
                int type = row * 2 + col + 1;
                if (type > count) break;
                FluidSlotSyncHandler handler = boardTankSyncHandlers.get(type);
                if (handler == null) continue;
                FluidSlot fluidSlot = new FluidSlot().syncHandler(handler)
                    .alwaysShowFull(false)
                    .size(18, slotHeight)
                    .tooltipBuilder(t -> {
                        t.clearText();
                        net.minecraftforge.fluids.FluidStack required = multiblock.getBoardTankRequiredFluid(type);
                        if (required != null) t.addLine("#" + type + " " + required.getLocalizedName());
                        net.minecraftforge.fluids.FluidStack fluid = handler.getValue();
                        if (fluid != null) {
                            t.addLine(EnumChatFormatting.AQUA + fluid.getLocalizedName() + EnumChatFormatting.RESET);
                            t.addLine(
                                StatCollector.translateToLocal("GT5U.tooltip.nac.module.boardprocessor.immersion_fluid")
                                    + " "
                                    + type
                                    + ": "
                                    + fluid.amount
                                    + " / "
                                    + multiblock.getBoardTankCapacity()
                                    + " L");
                        } else {
                            t.addLine(
                                EnumChatFormatting.GRAY
                                    + StatCollector.translateToLocal("GT5U.tooltip.nac.module.boardprocessor.empty"));
                        }
                        t.addLine(
                            EnumChatFormatting.GREEN
                                + StatCollector.translateToLocal("GT5U.tooltip.nac.module.boardprocessor.impurity")
                                + ": "
                                + String.format(
                                    "%.1f%%",
                                    boardImpuritySyncValues.get(type)
                                        .getDoubleValue() * 100));
                        t.addLine(boardStatusText(type));
                    });
                line.child(fluidSlot);
            }
            grid.child(line);
        }
        return grid;
    }

    private String boardStatusText(int type) {
        IntSyncValue status = boardStatusSyncValues.get(type);
        return StatCollector
            .translateToLocal("machine.nanoscale.board.state." + (status == null ? 0 : status.getValue()));
    }

    private ModularPanel createBoardSettingsPanel(ModularPanel parent, PanelSyncManager syncManager) {
        IntSyncValue threshold = syncManager.findSyncHandler("boardAutoFlush", IntSyncValue.class);
        ModularPanel panel = new ModularPanel("nsfBoardSettings").relative(parent)
            .center()
            .size(186, 218)
            .widgetTheme("backgroundPopup");
        panel.child(
            new TextWidget<>(IKey.lang("machine.nanoscale.board.title")).pos(8, 8)
                .width(152)
                .scale(0.8f));
        panel.child(
            ButtonWidget.panelCloseButton()
                .size(12)
                .top(5)
                .right(5));
        panel.child(
            new TextWidget<>(IKey.lang("machine.nanoscale.board.threshold")).pos(8, 30)
                .width(126)
                .scale(0.7f));
        panel.child(
            new TextFieldWidget().numbersInt(1, 100)
                .defaultNumber(100)
                .setTextAlignment(Alignment.CENTER)
                .value(threshold)
                .pos(138, 26)
                .size(40, 18));
        ListWidget<IWidget, ?> list = new ListWidget<>().pos(8, 50)
            .size(170, 160);
        list.child(
            new TextWidget<>(IKey.lang("machine.nanoscale.board.help")).fullWidth()
                .scale(0.7f)
                .marginBottom(5));
        for (int type = 1; type <= multiblock.getBoardTankTypeCount(); type++) {
            final int tankType = type;
            Flow row = Flow.column()
                .fullWidth()
                .coverChildrenHeight()
                .marginBottom(5)
                .childPadding(2);
            net.minecraftforge.fluids.FluidStack required = multiblock.getBoardTankRequiredFluid(type);
            row.child(
                new TextWidget<>("#" + type + " " + (required == null ? "" : required.getLocalizedName())).fullWidth()
                    .scale(0.7f));
            row.child(
                Flow.row()
                    .fullWidth()
                    .height(18)
                    .childPadding(4)
                    .child(
                        new TextWidget<>(IKey.dynamic(() -> boardStatusText(tankType))).expanded()
                            .height(18)
                            .scale(0.7f))
                    .child(
                        new ButtonWidget<>().size(50, 18)
                            .overlay(IKey.lang("machine.nanoscale.board.flush"))
                            .onMousePressed(button -> {
                                syncManager.callSyncedAction("flushBoard" + tankType, ignored -> {});
                                return true;
                            })));
            list.child(row);
        }
        return panel.child(list);
    }
}
