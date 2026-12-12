package com.MessTech.common.machine.AIC;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ProgressWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.api.modularui2.GTGuiTextures;

/** Native compact terminal with server-authoritative mode/settlement controls and the real prepaid progress. */
public final class MTAICIndustrialGui extends MTAICModuleGui<MTAICIndustrialModule> {

    private IntSyncValue mode;
    private IntSyncValue remaining;
    private IntSyncValue total;
    private IntSyncValue parallel;
    private IntSyncValue pending;
    private IntSyncValue mechanism;
    private IntSyncValue fallback;
    private StringSyncValue paid;
    private StringSyncValue mechanismKey;
    private BooleanSyncValue average;

    public MTAICIndustrialGui(MTAICIndustrialModule machine) {
        super(machine);
    }

    @Override
    protected boolean shouldDisplayVoidExcess() {
        return false;
    }

    @Override
    protected boolean shouldDisplayInputSeparation() {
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
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        mode = syncManager.findSyncHandler("machineMode", IntSyncValue.class);
        remaining = new IntSyncValue(multiblock::remainingTicks);
        total = new IntSyncValue(multiblock::totalTicks);
        parallel = new IntSyncValue(multiblock::runningParallel);
        pending = new IntSyncValue(multiblock::pendingTypes);
        mechanism = new IntSyncValue(multiblock::mechanismValue);
        paid = new StringSyncValue(multiblock::paidEnergy);
        mechanismKey = new StringSyncValue(multiblock::mechanismKey);
        syncManager.syncValue("industrialRemaining", remaining);
        syncManager.syncValue("industrialTotal", total);
        syncManager.syncValue("industrialParallel", parallel);
        syncManager.syncValue("industrialPending", pending);
        syncManager.syncValue("industrialMechanism", mechanism);
        syncManager.syncValue("industrialPaid", paid);
        syncManager.syncValue("industrialMechanismKey", mechanismKey);
        if (multiblock instanceof MTAICPhaseSeparationModule separation) {
            average = new BooleanSyncValue(separation::averageOutputs, separation::setAverageOutputs).allowC2S();
            fallback = new IntSyncValue(separation::fallbackReason);
            syncManager.syncValue("industrialAverage", average);
            syncManager.syncValue("industrialFallback", fallback);
        }
    }

    @Override
    protected Flow createButtonColumn(ModularPanel panel, PanelSyncManager syncManager) {
        Flow column = super.createButtonColumn(panel, syncManager);
        if (multiblock.totalMachineMode() > 1) column.child(
            new ButtonWidget<>().overlay(GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_DEFAULT)
                .tooltip(
                    t -> t
                        .addLine(
                            IKey.dynamic(
                                () -> StatCollector.translateToLocalFormatted(
                                    "aic.industrial.gui.mode",
                                    multiblock.getMachineModeName(mode.getIntValue()))))
                        .addLine(IKey.lang("aic.industrial.gui.idleOnly")))
                .onMousePressed(button -> {
                    if (remaining.getIntValue() == 0) {
                        int count = multiblock.totalMachineMode();
                        mode.setIntValue((mode.getIntValue() + (button == 1 ? count - 1 : 1)) % count);
                    }
                    return true;
                }));
        if (average != null) column.child(
            new ButtonWidget<>().overlay(GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_SEPARATOR)
                .tooltip(
                    t -> t
                        .addLine(
                            IKey.dynamic(
                                () -> StatCollector.translateToLocal(
                                    average.getBoolValue() ? "aic.industrial.gui.averageOn"
                                        : "aic.industrial.gui.averageOff")))
                        .addLine(IKey.lang("aic.industrial.gui.averageHelp"))
                        .addLine(IKey.lang("aic.industrial.gui.idleSetting")))
                .onMousePressed(button -> {
                    if (remaining.getIntValue() == 0) average.setBoolValue(!average.getBoolValue());
                    return true;
                }));
        return column;
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        return super.createTerminalTextWidget(syncManager, parent)
            .child(
                new ProgressWidget().progress(
                    () -> total.getIntValue() <= 0 ? 0.0 : 1.0 - (double) remaining.getIntValue() / total.getIntValue())
                    .texture(GTGuiTextures.PROGRESSBAR_ARROW_STANDARD, 80)
                    .size(80, 10)
                    .setEnabledIf(w -> remaining.getIntValue() > 0))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        "aic.industrial.gui.progress",
                        String.format("%,d", total.getIntValue() - remaining.getIntValue()),
                        String.format("%,d", total.getIntValue())))
                    .style(EnumChatFormatting.WHITE)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> remaining.getIntValue() > 0))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        "aic.industrial.gui.parallel",
                        String.format("%,d", parallel.getIntValue())))
                    .style(EnumChatFormatting.WHITE)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> remaining.getIntValue() > 0))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted("aic.industrial.gui.paid", paid.getStringValue()))
                    .style(EnumChatFormatting.WHITE)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> total.getIntValue() > 0))
            .child(
                IKey.dynamic(
                    () -> StatCollector
                        .translateToLocalFormatted(mechanismKey.getStringValue(), mechanism.getIntValue()))
                    .style(EnumChatFormatting.WHITE)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(
                        w -> !mechanismKey.getStringValue()
                            .isEmpty()))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted("aic.industrial.gui.pending", pending.getIntValue()))
                    .style(EnumChatFormatting.WHITE)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> pending.getIntValue() > 0))
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocal(
                        "aic.industrial.gui.fallback." + (fallback == null ? 0 : fallback.getIntValue())))
                    .style(EnumChatFormatting.YELLOW)
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> fallback != null && fallback.getIntValue() > 0));
    }
}
