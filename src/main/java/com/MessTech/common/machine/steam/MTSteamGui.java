package com.MessTech.common.machine.steam;

import static net.minecraft.util.StatCollector.translateToLocal;
import static net.minecraft.util.StatCollector.translateToLocalFormatted;

import java.util.function.Supplier;

import com.MessTech.common.gui.MTGuiTextures;
import com.cleanroommc.modularui.api.drawable.IDrawable;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.utils.Color;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widget.Widget;
import com.cleanroommc.modularui.widgets.CycleButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

abstract class MTSteamGui<T extends MTSteamMultiBlockBase<T>> extends MTEMultiBlockBaseGui<T> {

    protected static final String PREFIX = "messtech.steam.gui.";
    protected final IntSyncValue overclock;

    protected MTSteamGui(T machine) {
        super(machine);
        overclock = new IntSyncValue(machine::getSteamOverclock, machine::setSteamOverclock).allowC2S();
    }

    @Override
    protected Widget<? extends Widget<?>> makeLogoWidget(PanelSyncManager syncManager, ModularPanel parent) {
        return new IDrawable.DrawableWidget(MTGuiTextures.PICTURE_MT_LOGO_STEAM).size(18)
            .marginTop(4);
    }

    @Override
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        syncManager.syncValue("steamOverclock", overclock);
    }

    @Override
    protected Flow createRightPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        return super.createRightPanelGapRow(parent, syncManager).child(
            new CycleButtonWidget().value(overclock)
                .length(MTSteamMultiBlockBase.MAX_STEAM_OVERCLOCK + 1)
                .size(30, 18)
                .overlay(IKey.dynamic(() -> translateToLocalFormatted(PREFIX + "oc_label", overclock.getIntValue())))
                .tooltipDynamic(
                    t -> t.addLine(translateToLocalFormatted(PREFIX + "overclock", overclock.getIntValue()))
                        .addLine(overclockDetails(overclock.getIntValue()))
                        .addLine(translateToLocal(PREFIX + "cycle")))
                .tooltipAutoUpdate(true));
    }

    protected abstract String overclockDetails(int level);

    protected static IWidget statusLine(Supplier<String> text) {
        return new TextWidget<>(IKey.dynamic(text)).scale(0.8f)
            .color(Color.WHITE.main)
            .textAlign(Alignment.CenterLeft)
            .fullWidth()
            .marginBottom(2);
    }
}
