package com.MessTech.common.machine.AIC;

import net.minecraft.util.StatCollector;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.api.modularui2.GTGuiTextures;

/** Native MTE terminal with module settings in the panel gap. */
public final class MTAICIndustrialGui extends MTAICModuleGui<MTAICIndustrialModule> {

    private IntSyncValue mode;
    private IntSyncValue remaining;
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
        syncManager.syncValue("industrialRemaining", remaining);
        if (multiblock instanceof MTAICPhaseSeparationModule separation) {
            average = new BooleanSyncValue(separation::averageOutputs, separation::setAverageOutputs).allowC2S();
            syncManager.syncValue("industrialAverage", average);
        }
    }

    @Override
    protected Flow createModuleButtonRow(ModularPanel panel, PanelSyncManager syncManager) {
        Flow column = super.createModuleButtonRow(panel, syncManager);
        if (multiblock.totalMachineMode() > 1) column.child(
            new ButtonWidget<>().size(18)
                .overlay(GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_DEFAULT)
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
            new ButtonWidget<>().size(18)
                .overlay(GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_SEPARATOR)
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
    protected String processingVoltageTitle() {
        return "aic.industrial.voltage.title";
    }

    @Override
    protected String processingVoltageHelp() {
        return "aic.industrial.voltage.help";
    }

}
