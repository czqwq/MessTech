package com.colossalchest2;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.colossalchest2.ColossalChests.Tier;

public class ToolGui extends GuiContainer {

    private final ToolContainer menu;
    private int page;

    public ToolGui(ToolContainer c) {
        super(c);
        menu = c;
        xSize = 224;
        ySize = 152;
    }

    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (page > 0) buttonList.add(new GuiButton(-1, width / 2 - 110, height / 2 + 28, 44, 18, "<"));
        if ((page + 1) * 8 < menu.materials.size())
            buttonList.add(new GuiButton(-2, width / 2 + 66, height / 2 + 28, 44, 18, ">"));
        for (int i = 0; i < 8 && page * 8 + i < menu.materials.size(); i++) buttonList.add(
            new GuiButton(
                page * 8 + i,
                width / 2 - 110 + (i % 2) * 112,
                height / 2 - 76 + (i / 2) * 28,
                106,
                20,
                new ItemStack(menu.materials.get(page * 8 + i).wall).getDisplayName()));
    }

    protected void actionPerformed(GuiButton b) {
        if (b.id < 0) {
            page += b.id == -1 ? -1 : 1;
            initGui();
            return;
        }
        mc.playerController.windowClick(inventorySlots.windowId, b.id, 0, ChestContainer.CUSTOM, mc.thePlayer);
        mc.thePlayer.closeScreen();
    }

    protected void drawGuiContainerBackgroundLayer(float p, int x, int y) {
        ItemStack held = mc.thePlayer.getHeldItem();
        Tier target = held == null ? null : ChestItem.target(held);
        String text = target == null
            ? StatCollector.translateToLocal("gui.colossalchests2.material_upgrade_tool.no_target")
            : StatCollector.translateToLocalFormatted(
                "gui.colossalchests2.material_upgrade_tool.target",
                new ItemStack(target.wall).getDisplayName());
        drawCenteredString(fontRendererObj, text, width / 2, height / 2 - 98, 0xffffff);
        drawCenteredString(
            fontRendererObj,
            StatCollector.translateToLocal("gui.colossalchests2.material_upgrade_tool.hint"),
            width / 2,
            height / 2 + 50,
            0xdddddd);

    }
}
