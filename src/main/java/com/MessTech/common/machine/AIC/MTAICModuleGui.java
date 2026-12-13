package com.MessTech.common.machine.AIC;

import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

import com.MessTech.common.gui.base.MTMultiMachineBaseGui;
import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.api.widget.IWidget;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.utils.Alignment;
import com.cleanroommc.modularui.value.LongValue;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.layout.Flow;
import com.cleanroommc.modularui.widgets.textfield.TextFieldWidget;

import gregtech.api.modularui2.GTGuiTextures;

/**
 * AIC 模块 GUI：黑色面板下方居中显示连接状态（同步自服务端），右侧按钮列保留结构检测，
 * 模块设置位于连接状态与右侧原生按钮之间的灰色空白区。
 */
public class MTAICModuleGui<T extends MTEAICModuleBase> extends MTMultiMachineBaseGui<T> {

    private static final int POWER_PANEL_WIDTH = 180;
    private static final int POWER_PANEL_HEIGHT = 54;

    private BooleanSyncValue connectionSync;
    private LongSyncValue voltageSync;

    public MTAICModuleGui(T multiblock) {
        super(multiblock);
    }

    @Override
    protected void registerSyncValues(PanelSyncManager syncManager) {
        super.registerSyncValues(syncManager);
        connectionSync = new BooleanSyncValue(multiblock::isConnected, multiblock::setConnected);
        syncManager.syncValue("aicModuleConnected", connectionSync);
        voltageSync = new LongSyncValue(multiblock::getProcessingVoltage, multiblock::setProcessingVoltage).allowC2S();
        syncManager.syncValue("aicModuleVoltage", voltageSync);
    }

    @Override
    protected Flow createLeftPanelGapRow(ModularPanel parent, PanelSyncManager syncManager) {
        return super.createLeftPanelGapRow(parent, syncManager).childPadding(2)
            .marginLeft(1)
            .child(createConnectionStatus());
    }

    @Override
    protected Flow createRightPanelGapRow(ModularPanel panel, PanelSyncManager syncManager) {
        return super.createRightPanelGapRow(panel, syncManager).childPadding(2)
            .child(createModuleButtonRow(panel, syncManager));
    }

    protected Flow createModuleButtonRow(ModularPanel panel, PanelSyncManager syncManager) {
        return Flow.row()
            .coverChildren()
            .childPadding(2)
            .child(createProcessingVoltageButton(syncManager, panel));
    }

    protected String processingVoltageTitle() {
        return "machine.aic.module.powerpanel.title";
    }

    protected String processingVoltageHelp() {
        return "machine.aic.module.powerpanel.voltage";
    }

    private IWidget createConnectionStatus() {
        return IKey.dynamic(() -> {
            final boolean linked = connectionSync != null ? connectionSync.getBoolValue() : multiblock.isConnected();
            final EnumChatFormatting color = linked ? EnumChatFormatting.GREEN : EnumChatFormatting.RED;
            final String state = StatCollector
                .translateToLocal(linked ? "machine.aic.module.connected" : "machine.aic.module.disconnected");
            return StatCollector.translateToLocal("machine.aic.module.status") + " " + color + state;
        })
            .style(EnumChatFormatting.BLACK)
            .alignment(Alignment.CENTER)
            .asWidget()
            .size(96, 16);
    }

    /** 神锻模块 Power Panel 的对应物：打开处理电压配置面板。 */
    private IWidget createProcessingVoltageButton(PanelSyncManager syncManager, ModularPanel parent) {
        final IPanelHandler panelHandler = syncManager
            .syncedPanel("aicModulePowerPanel", true, (subSync, handler) -> openPowerPanel(syncManager, parent));
        return new ButtonWidget<>().size(18)
            .tooltip(
                t -> t.addLine(StatCollector.translateToLocal("machine.aic.module.powerpanel.button"))
                    .addLine(EnumChatFormatting.GRAY + StatCollector.translateToLocal(processingVoltageHelp())))
            .overlay(GTGuiTextures.TT_OVERLAY_BUTTON_POWER_PANEL)
            .onMousePressed(button -> {
                if (!panelHandler.isPanelOpen()) {
                    panelHandler.openPanel();
                } else {
                    panelHandler.closePanel();
                }
                return true;
            });
    }

    private ModularPanel openPowerPanel(PanelSyncManager syncManager, ModularPanel parent) {
        final ModularPanel panel = new ModularPanel("aicModulePowerPanel").size(POWER_PANEL_WIDTH, POWER_PANEL_HEIGHT)
            .relative(parent)
            .leftRel(1)
            .topRel(0.5f);
        final Flow column = Flow.column()
            .full()
            .paddingTop(4);
        column.child(
            IKey.lang(processingVoltageTitle())
                .asWidget()
                .marginBottom(4));
        column.child(
            new TextFieldWidget().formatAsInteger(true)
                .numbersLong(() -> 1L, () -> Long.MAX_VALUE)
                .setTextAlignment(Alignment.CENTER)
                .value(new LongValue.Dynamic(voltageSync::getLongValue, voltageSync::setLongValue))
                .size(POWER_PANEL_WIDTH - 8, 18));
        panel.child(column);
        return panel;
    }
}
