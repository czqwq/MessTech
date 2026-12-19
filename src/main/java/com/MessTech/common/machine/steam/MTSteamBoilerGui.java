package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.CycleButtonWidget;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.api.modularui2.GTGuiTextures;

public final class MTSteamBoilerGui extends MTSteamGui<MTSteamBoiler> {

    private final IntSyncValue throttle;
    private final IntSyncValue effectiveThrottle;
    private final BooleanSyncValue circuit;
    private final BooleanSyncValue wireless;

    public MTSteamBoilerGui(MTSteamBoiler boiler) {
        super(boiler);
        throttle = new IntSyncValue(boiler::getThrottle, boiler::setThrottle).allowC2S();
        effectiveThrottle = new IntSyncValue(boiler::getEffectiveThrottle);
        circuit = new BooleanSyncValue(boiler::isThrottleOverridden);
        wireless = new BooleanSyncValue(boiler::isWirelessOutput, boiler::setWirelessOutput).allowC2S();
    }

    @Override
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        syncManager.syncValue("steamThrottle", throttle);
        syncManager.syncValue("steamEffectiveThrottle", effectiveThrottle);
        syncManager.syncValue("steamThrottleCircuit", circuit);
        syncManager.syncValue("wirelessSteam", wireless);
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        return Flow.row()
            .coverChildrenWidth()
            .fullHeight()
            .child(
                new CycleButtonWidget().value(throttle)
                    .length(26)
                    .size(60, 18)
                    .overlay(IKey.dynamic(() -> translateToLocalFormatted(PREFIX + "throttle", throttle.getIntValue())))
                    .tooltipDynamic(
                        t -> t.addLine(throttleStatus())
                            .addLine(translateToLocal(PREFIX + "circuit_help"))
                            .addLine(translateToLocal(PREFIX + "cycle")))
                    .tooltipAutoUpdate(true))
            .child(
                new ToggleButton().value(wireless)
                    .overlay(false, GTGuiTextures.OVERLAY_BUTTON_WIRELESS_OFF)
                    .overlay(true, GTGuiTextures.OVERLAY_BUTTON_WIRELESS_ON)
                    .tooltipDynamic(
                        t -> t.addLine(outputStatus())
                            .addLine(translateToLocal(PREFIX + "switch_output")))
                    .tooltipAutoUpdate(true));
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        IntSyncValue target = new IntSyncValue(multiblock::getTargetSteamPerTick);
        IntSyncValue steam = new IntSyncValue(multiblock::getCurrentSteamPerTick);
        IntSyncValue water = new IntSyncValue(multiblock::getCurrentWaterPerTick);
        LongSyncValue detectedWater = new LongSyncValue(multiblock::getDetectedWater);
        LongSyncValue reserve = new LongSyncValue(multiblock::getFuelReserve);
        syncManager.syncValue("steamTargetRate", target);
        syncManager.syncValue("steamRate", steam);
        syncManager.syncValue("waterRate", water);
        syncManager.syncValue("detectedWater", detectedWater);
        syncManager.syncValue("steamReserve", reserve);
        return super.createTerminalTextWidget(syncManager, parent)
            .child(
                statusLine(
                    () -> translateToLocalFormatted(
                        PREFIX + "production",
                        formatNumber(steam.getIntValue()),
                        formatNumber(target.getIntValue()))))
            .child(
                statusLine(
                    () -> translateToLocalFormatted(
                        PREFIX + "water",
                        formatNumber(detectedWater.getLongValue()),
                        formatNumber(water.getIntValue()))))
            .child(
                statusLine(() -> translateToLocalFormatted(PREFIX + "reserve", formatNumber(reserve.getLongValue()))))
            .child(statusLine(this::outputStatus))
            .child(statusLine(this::throttleStatus))
            .child(statusLine(() -> overclockDetails(overclock.getIntValue())));
    }

    private String outputStatus() {
        return translateToLocal(PREFIX + (wireless.getBoolValue() ? "wireless" : "hatch"));
    }

    private String throttleStatus() {
        return translateToLocalFormatted(
            PREFIX + (circuit.getBoolValue() ? "circuit" : "manual"),
            effectiveThrottle.getIntValue());
    }

    @Override
    protected String overclockDetails(int level) {
        return translateToLocalFormatted(PREFIX + "boiler_oc", 1.0 + 0.5 * level, level == 0 ? 1 : level + 2);
    }
}
