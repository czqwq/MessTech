package com.MessTech.common.pattern;

import net.minecraft.util.StatCollector;

import com.MessTech.common.machine.hatch.MTMachinePatternInput;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widget.ParentWidget;
import com.cleanroommc.modularui.widgets.ButtonWidget;

import gregtech.api.modularui2.GTGuiTextures;
import gregtech.common.gui.modularui.hatch.MTEHatchCraftingInputMEGui;

/** Keeps all native circuit/manual-input controls and adds core diagnostics below the pattern grid. */
public final class MachinePatternInputGui extends MTEHatchCraftingInputMEGui {

    private final MTMachinePatternInput input;

    public MachinePatternInputGui(MTMachinePatternInput input) {
        super(input);
        this.input = input;
    }

    @Override
    protected int getBasePanelHeight() {
        return super.getBasePanelHeight() + 38;
    }

    @Override
    protected ParentWidget<?> createContentSection(ModularPanel panel, PanelSyncManager sync) {
        StringSyncValue status = new StringSyncValue(input::connectionStatus);
        StringSyncValue coordinates = new StringSyncValue(input::coreCoordinates);
        BooleanSyncValue bound = new BooleanSyncValue(() -> input.link() != null);
        IntSyncValue dim = new IntSyncValue(() -> input.link() == null ? 0 : input.link().position.dimension);
        IntSyncValue x = new IntSyncValue(() -> input.link() == null ? 0 : input.link().position.x);
        IntSyncValue y = new IntSyncValue(() -> input.link() == null ? 0 : input.link().position.y);
        IntSyncValue z = new IntSyncValue(() -> input.link() == null ? 0 : input.link().position.z);
        sync.syncValue("mtStatus", status);
        sync.syncValue("mtCoordinates", coordinates);
        sync.syncValue("mtBound", bound);
        sync.syncValue("mtDim", dim);
        sync.syncValue("mtX", x);
        sync.syncValue("mtY", y);
        sync.syncValue("mtZ", z);
        return super.createContentSection(panel, sync)
            .child(
                IKey.dynamic(() -> StatCollector.translateToLocal(status.getStringValue()))
                    .asWidget()
                    .pos(0, 76)
                    .size(142, 12))
            .child(
                IKey.dynamic(coordinates::getStringValue)
                    .asWidget()
                    .pos(0, 90)
                    .size(142, 12))
            .child(
                new ButtonWidget<>().size(18)
                    .pos(144, 82)
                    .overlay(GTGuiTextures.OVERLAY_BUTTON_HIGHLIGHT_BLOCK)
                    .addTooltipLine(StatCollector.translateToLocal("machine.pattern.highlight"))
                    .onMousePressed(button -> {
                        if (button == 0 && bound.getBoolValue())
                            highlight(dim.getIntValue(), x.getIntValue(), y.getIntValue(), z.getIntValue());
                        return true;
                    }));
    }

    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    private static void highlight(int dimension, int x, int y, int z) {
        var player = net.minecraft.client.Minecraft.getMinecraft().thePlayer;
        if (player == null) return;
        com.MessTech.common.render.highlight.BlockPosHighlighter.highlight(player, dimension, x, y, z);
        player.closeScreen();
    }
}
