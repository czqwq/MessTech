package com.MessTech.common.machine.steam;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatFluid;
import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.ListWidget;

import gregtech.api.enums.GTValues;
import gregtech.api.modularui2.GTWidgetThemes;
import gregtech.common.gui.modularui.widget.CircularGaugeDrawable;
import gregtech.common.gui.modularui.widget.SteamGaugeWidget;

public final class MTSteamMachineGui extends MTSteamGui<MTSteamMachine> {

    private final LongSyncValue steam;

    public MTSteamMachineGui(MTSteamMachine machine) {
        super(machine);
        steam = new LongSyncValue(machine::getSteamStoredLitres);
    }

    @Override
    public ModularPanel build(PosGuiData guiData, PanelSyncManager syncManager, UISettings uiSettings) {
        LongSyncValue capacity = new LongSyncValue(multiblock::getSteamCapacityLitres);
        syncManager.syncValue("steamStored", steam);
        syncManager.syncValue("maxSteam", capacity);

        // The stock steam gauge accepts only int syncers. A pair of huge hatches already exceeds that range.
        ParentWidget<?> gauge = new ParentWidget<>().coverChildren()
            .child(
                new Widget<>().widgetTheme(GTWidgetThemes.STEAM_GAUGE)
                    .tooltipDynamic(
                        t -> t.addLine(
                            translateToLocalFormatted(
                                "GT5U.machines.steam.amount",
                                formatNumber(steam.getLongValue()),
                                formatFluid(capacity.getLongValue()))))
                    .tooltipAutoUpdate(true))
            .child(
                new CircularGaugeDrawable(
                    () -> capacity.getLongValue() == 0 ? 0 : (double) steam.getLongValue() / capacity.getLongValue())
                        .asWidget()
                        .widgetTheme(GTWidgetThemes.STEAM_GAUGE_NEEDLE)
                        .top(SteamGaugeWidget.GAUGE_SIZE / 2)
                        .left(SteamGaugeWidget.GAUGE_SIZE / 2));
        return super.build(guiData, syncManager, uiSettings).child(
            gauge.rightRel(1)
                .top(8));
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager syncManager, ModularPanel parent) {
        IntSyncValue tier = new IntSyncValue(multiblock::getTierRecipes);
        IntSyncValue parallel = new IntSyncValue(multiblock::getMaxParallelRecipes);
        LongSyncValue demand = new LongSyncValue(() -> multiblock.mMaxProgresstime > 0 ? -multiblock.lEUt : 0L);
        syncManager.syncValue("steamRecipeTier", tier);
        syncManager.syncValue("steamParallel", parallel);
        syncManager.syncValue("steamDemand", demand);
        return super.createTerminalTextWidget(syncManager, parent)
            .child(
                statusLine(
                    () -> translateToLocalFormatted(
                        PREFIX + (steam.getLongValue() < demand.getLongValue() ? "waiting" : "demand"),
                        formatNumber(demand.getLongValue()))))
            .child(
                statusLine(
                    () -> translateToLocalFormatted(
                        PREFIX + "processing",
                        GTValues.VN[tier.getIntValue()],
                        parallel.getIntValue())))
            .child(statusLine(() -> overclockDetails(overclock.getIntValue())));
    }

    @Override
    protected String overclockDetails(int level) {
        return translateToLocalFormatted(PREFIX + "processing_oc", 1 << level, 1 << (2 * level));
    }
}
