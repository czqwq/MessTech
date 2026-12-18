package com.colossalchest2.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.WallContainer;

public final class WallGui extends GuiContainer {

    private final WallContainer menu;
    private int face;

    public WallGui(WallContainer menu) {
        super(menu);
        this.menu = menu;
        face = menu.face;
        ySize = 180;
    }

    private String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("gui.colossalchests2." + key, args);
    }

    private void button(int id, int x, int y, int width) {
        buttonList.add(new GuiButton(id, guiLeft + x, guiTop + y, width, 18, ""));
    }

    @Override
    public void initGui() {
        super.initGui();
        if (menu.part == Part.DISPLAY) {
            button(50, 32, 21, 136);
            for (int i = 0; i < 4; i++) button(i + 20, 8 + i % 2 * 81, 43 + i / 2 * 20, 79);
        } else if (menu.part.io()) button(10, 8, 49, 160);
        else if (menu.part == Part.MAGNET) for (int i = 0; i < 4; i++) button(11 + i, 10 + i * 40, 50, 36);
    }

    private int filterAt(int x, int y) {
        int dx = x - guiLeft - 7;
        if (dx < 0 || y < guiTop + 21 || y >= guiTop + 39) return -1;
        int slot = dx / 18;
        if (menu.part == Part.DISPLAY) return slot == 0 ? face : -1;
        return slot < menu.filters() ? slot : -1;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        int filter = filterAt(x, y);
        if (filter >= 0) mc.playerController.sendEnchantPacket(menu.windowId, filter);
        else super.mouseClicked(x, y, button);
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b.id == 50) face = (face + 1) % 6;
        else mc.playerController.sendEnchantPacket(menu.windowId, b.id >= 20 ? b.id + face * 4 : b.id);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int x, int y) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, 0xffc6c6c6);
        fontRendererObj
            .drawString(new ItemStack(menu.tile.block()).getDisplayName(), guiLeft + 8, guiTop + 7, 0x404040);
        for (Object obj : buttonList) {
            GuiButton b = (GuiButton) obj;
            if (b.id == 50) b.displayString = tr("face." + face) + "  >";
            else if (b.id >= 20) {
                int option = b.id - 20;
                boolean value = menu.tile.enabled(face, option);
                b.displayString = option == 0 ? tr(value ? "display.shown" : "display.hidden")
                    : tr(
                        "display." + new String[] { "", "count", "fill_level", "upgrade_indicators" }[option],
                        value ? "+" : "-");
            } else if (b.id == 10)
                b.displayString = tr("wall.mode." + new String[] { "both", "input", "output" }[menu.tile.mode]);
            else b.displayString = new String[] { "-8", "-1", "+1", "+8" }[b.id - 11];
        }
        if (menu.part == Part.MAGNET)
            drawCenteredString(fontRendererObj, tr("range", menu.tile.range), guiLeft + 88, guiTop + 30, 0xffffff);
        if (menu.part == Part.REDSTONE)
            fontRendererObj.drawString(tr("signal", menu.tile.signal), guiLeft + 34, guiTop + 26, 0x404040);
        if (menu.filters() > 0 && menu.part != Part.DISPLAY)
            fontRendererObj.drawString(tr("ghost"), guiLeft + 8, guiTop + 76, 0x404040);
        for (Object obj : inventorySlots.inventorySlots) {
            net.minecraft.inventory.Slot slot = (net.minecraft.inventory.Slot) obj;
            well(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition);
        }
        for (int i = 0; i < (menu.part == Part.DISPLAY ? 1 : menu.filters()); i++) {
            int sx = guiLeft + 8 + i * 18, sy = guiTop + 22;
            well(sx, sy);
            ItemStack stack = menu.tile.filters[menu.part == Part.DISPLAY ? face : i];
            if (stack != null)
                itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, sx, sy);
        }
    }

    private void well(int x, int y) {
        drawRect(x - 1, y - 1, x + 17, y + 17, 0xffeeeeee);
        drawRect(x - 1, y - 1, x + 16, y + 16, 0xff686868);
        drawRect(x, y, x + 16, y + 16, 0xff909090);
    }

    @Override
    public void drawScreen(int x, int y, float partial) {
        super.drawScreen(x, y, partial);
        int filter = filterAt(x, y);
        if (filter >= 0 && mc.thePlayer.inventory.getItemStack() == null) {
            ItemStack item = menu.tile.filters[filter];
            if (item != null) renderToolTip(item, x, y);
            else drawCreativeTabHoveringText(tr("ghost"), x, y);
        }
    }
}
