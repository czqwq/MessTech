package com.refinedmods.refinedstorage.legacy.security;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The eight rows fit on a 1.7.10 screen without the stretching menu scrollbar. */
@SideOnly(Side.CLIENT)
final class SecurityCardScreen extends GuiContainer {

    private static final ResourceLocation BACKGROUND = new ResourceLocation(
        RefinedStorage.MODID,
        "textures/gui/security/card.png");
    private static final int DONE = 100;
    private static final Permission[] ROWS = Permission.values();
    private final SecurityCardContainer menu;
    private final GuiButton[] reset = new GuiButton[ROWS.length];
    private GuiButton resetAll;
    private GuiButton denyAll;

    SecurityCardScreen(SecurityCardContainer menu) {
        super(menu);
        this.menu = menu;
        xSize = 224;
        ySize = 196;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (!SecurityCards.fallback(menu.held())) {
            buttonList
                .add(new GuiButton(SecurityCardContainer.UNBIND, guiLeft + 8, guiTop + 4, 70, 14, label("unbind")));
            buttonList.add(new GuiButton(SecurityCardContainer.PREVIOUS, guiLeft + 82, guiTop + 4, 16, 14, "<"));
            buttonList.add(new GuiButton(SecurityCardContainer.NEXT, guiLeft + 201, guiTop + 4, 16, 14, ">"));
        }
        for (int i = 0; i < ROWS.length; i++) {
            int y = guiTop + 20 + i * 18;
            buttonList.add(new PermissionButton(i, guiLeft + 9, y));
            reset[i] = new GuiButton(SecurityCardContainer.RESET + i, guiLeft + 171, y, 44, 16, label("reset"));
            buttonList.add(reset[i]);
        }
        denyAll = new GuiButton(SecurityCardContainer.DENY_ALL, guiLeft + 30, guiTop + 169, 62, 18, label("deny_all"));
        resetAll = new GuiButton(
            SecurityCardContainer.RESET_ALL,
            guiLeft + 96,
            guiTop + 169,
            62,
            18,
            label("reset_all"));
        buttonList.add(denyAll);
        buttonList.add(resetAll);
        buttonList
            .add(new GuiButton(DONE, guiLeft + 162, guiTop + 169, 54, 18, StatCollector.translateToLocal("gui.done")));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == DONE) mc.thePlayer.closeScreen();
        else mc.playerController.sendEnchantPacket(menu.windowId, button.id);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(BACKGROUND);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);
        resetAll.enabled = false;
        denyAll.enabled = false;
        ItemStack card = menu.held();
        for (int i = 0; i < ROWS.length; i++) {
            reset[i].enabled = SecurityCards.modified(card, ROWS[i]);
            resetAll.enabled |= reset[i].enabled;
            denyAll.enabled |= SecurityCards.allowed(card, ROWS[i]);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        ItemStack card = menu.held();
        if (SecurityCards.fallback(card)) {
            fontRendererObj.drawString(label("everyone"), 8, 7, 0x404040);
        } else {
            String name = fontRendererObj.trimStringToWidth(SecurityCards.name(card), 100);
            fontRendererObj.drawString(name, 150 - fontRendererObj.getStringWidth(name) / 2, 7, 0x17334C);
        }
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        super.drawScreen(x, y, ticks);
        int row = (y - guiTop - 20) / 18;
        boolean onRows = x >= guiLeft + 9 && x < guiLeft + 170 && y >= guiTop + 20 && row < ROWS.length;
        if (onRows) {
            Permission permission = ROWS[row];
            List<String> tooltip = new ArrayList<>();
            tooltip.add(StatCollector.translateToLocal(permission.key));
            wrap(tooltip, StatCollector.translateToLocal(permission.key + ".description"));
            if (SecurityCards.modified(menu.held(), permission)) tooltip.add(label("modified"));
            drawHoveringText(tooltip, x, y, fontRendererObj);
        } else if (x >= guiLeft + 8 && x < guiLeft + 217
            && y >= guiTop + 4
            && y < guiTop + 18
            && !SecurityCards.fallback(menu.held())) {
                List<String> tooltip = new ArrayList<>();
                wrap(tooltip, label(x < guiLeft + 82 ? "unbind_hint" : "cycle"));
                drawHoveringText(tooltip, x, y, fontRendererObj);
            }
    }

    @SuppressWarnings("unchecked")
    private void wrap(List<String> lines, String text) {
        lines.addAll(fontRendererObj.listFormattedStringToWidth(text, Math.min(196, width / 2 - 20)));
    }

    private static String label(String key) {
        return StatCollector.translateToLocal("refinedstorage.security." + key);
    }

    private final class PermissionButton extends GuiButton {

        PermissionButton(int index, int x, int y) {
            super(index, x, y, 160, 16, StatCollector.translateToLocal(ROWS[index].key));
        }

        @Override
        public void drawButton(Minecraft minecraft, int x, int y) {
            int left = xPosition;
            int top = yPosition;
            boolean hover = mousePressed(minecraft, x, y);
            if (hover) drawRect(left, top, left + width, top + height, 0xFFBBDBED);
            else if ((id & 1) != 0) drawRect(left, top, left + width, top + height, 0xFFD1D1D1);
            boolean allowed = SecurityCards.allowed(menu.held(), ROWS[id]);
            boolean dirty = SecurityCards.modified(menu.held(), ROWS[id]);
            int color = allowed ? 0x18632C : 0x972725;
            FontRenderer font = minecraft.fontRenderer;
            String state = label(allowed ? "allow" : "deny");
            int right = left + width - 5 - font.getStringWidth(state);
            font.drawString(
                font.trimStringToWidth(displayString + (dirty ? " *" : ""), right - left - 11),
                left + 5,
                top + 4,
                0x202020);
            font.drawString(state, right, top + 4, color);
        }
    }
}
