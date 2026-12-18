package com.colossalchest2;

import net.minecraft.client.gui.inventory.GuiContainer;

import org.lwjgl.opengl.GL11;

public class MiniGui extends GuiContainer {

    public MiniGui(MiniContainer container) {
        super(container);
        xSize = 176;
        ySize = 166;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GL11.glColor4f(1, 1, 1, 1);
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, 0xffc6c6c6);
        for (net.minecraft.inventory.Slot slot : inventorySlots.inventorySlots) {
            int x = guiLeft + slot.xDisplayPosition, y = guiTop + slot.yDisplayPosition;
            drawRect(x - 1, y - 1, x + 17, y + 17, 0xffffffff);
            drawRect(x - 1, y - 1, x + 16, y + 16, 0xff383838);
            drawRect(x, y, x + 16, y + 16, 0xff8b8b8b);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        MiniTile tile = ((MiniContainer) inventorySlots).tile;
        String title = tile.hasCustomInventoryName() ? tile.getInventoryName()
            : net.minecraft.util.StatCollector.translateToLocal(tile.getInventoryName());
        fontRendererObj.drawString(fontRendererObj.trimStringToWidth(title, 160), 8, 6, 0x404040);
        fontRendererObj
            .drawString(net.minecraft.util.StatCollector.translateToLocal("container.inventory"), 8, 72, 0x404040);
    }
}
