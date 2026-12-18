package com.MessTech.common.gui;

import net.minecraft.util.StatCollector;

import com.MessTech.common.machine.AIC.MTAIC;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ListWidget;
import com.cleanroommc.modularui.widgets.ToggleButton;
import com.cleanroommc.modularui.widgets.layout.Flow;

import gregtech.api.modularui2.GTGuiTextures;
import gregtech.common.gui.modularui.multiblock.base.MTEMultiBlockBaseGui;

/** Native Godforge terminal, buttons and heat sink, with AIC-specific telemetry. */
public class MTAICGui extends MTEMultiBlockBaseGui<MTAIC> {

    public MTAICGui(MTAIC multiblock) {
        super(multiblock);
    }

    @Override
    protected void initCustomIcons() {
        customIcons.put("power_switch_disabled", GTGuiTextures.TT_OVERLAY_BUTTON_POWER_SWITCH_DISABLED);
        customIcons.put("power_switch_on", GTGuiTextures.TT_OVERLAY_BUTTON_POWER_SWITCH_ON);
        customIcons.put("power_switch_off", GTGuiTextures.TT_OVERLAY_BUTTON_POWER_SWITCH_OFF);
    }

    @Override
    protected ModularPanel getBasePanel(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        return super.getBasePanel(data, sync, settings).child(
            GTGuiTextures.PICTURE_HEAT_SINK_16x8.asWidget()
                .size(16, 8)
                .bottom(1)
                .right(8));
    }

    @Override
    protected void registerSyncValues(PanelSyncManager sync) {
        super.registerSyncValues(sync);
        sync.syncValue("aicRings", new IntSyncValue(multiblock::getRingTier));
        sync.syncValue("aicLimit", new IntSyncValue(multiblock::getModuleLimit));
        sync.syncValue(
            "aicInstalled",
            new IntSyncValue(
                () -> multiblock.getModuleHatches()
                    .size()));
        sync.syncValue("aicConnected", new IntSyncValue(multiblock::getConnectedModuleCount));
        sync.syncValue(
            "aicRotation",
            new BooleanSyncValue(multiblock::isRingRotationEnabled, multiblock::setRingRotationEnabled).allowC2S());
    }

    @Override
    protected ListWidget<IWidget, ?> createTerminalTextWidget(PanelSyncManager sync, ModularPanel panel) {
        IntSyncValue rings = sync.findSyncHandler("aicRings", IntSyncValue.class);
        IntSyncValue limit = sync.findSyncHandler("aicLimit", IntSyncValue.class);
        IntSyncValue installed = sync.findSyncHandler("aicInstalled", IntSyncValue.class);
        IntSyncValue connected = sync.findSyncHandler("aicConnected", IntSyncValue.class);
        return super.createTerminalTextWidget(sync, panel).child(
            IKey.lang("machine.aic.gui.title")
                .asWidget()
                .fullWidth())
            .child(
                IKey.dynamic(() -> StatCollector.translateToLocalFormatted("machine.aic.gui.rings", rings.getValue()))
                    .asWidget()
                    .fullWidth())
            .child(
                IKey.dynamic(
                    () -> StatCollector.translateToLocalFormatted(
                        "machine.aic.gui.modules",
                        connected.getValue(),
                        installed.getValue(),
                        limit.getValue()))
                    .asWidget()
                    .fullWidth())
            .child(
                IKey.lang("machine.aic.gui.excess")
                    .asWidget()
                    .fullWidth()
                    .setEnabledIf(w -> installed.getValue() > limit.getValue()));
    }

    @Override
    protected Flow createPanelGap(ModularPanel panel, PanelSyncManager sync) {
        return Flow.row()
            .fullWidth()
            .height(getTextBoxToInventoryGap())
            .paddingLeft(5)
            .childPadding(3)
            .child(createStructureUpdateButton(sync))
            .child(
                new ToggleButton().size(18)
                    .syncHandler("aicRotation")
                    .overlay(GTGuiTextures.OVERLAY_BUTTON_CYCLIC)
                    .tooltipBuilder(t -> t.addLine(IKey.lang("machine.aic.gui.rotation"))));
    }
}
