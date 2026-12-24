/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.OC2;

/** OC2's standalone sprites. 1.7.10 has no GUI sprite atlas or nine-slice metadata support. */
@SideOnly(Side.CLIENT)
enum GuiSprite {

    PANEL("sprites/ui/panel", 336, 208),
    TOOLBAR("sprites/ui/toolbar", 19, 48),
    INSET("sprites/ui/inset", 54, 26),
    BLACK("sprites/ui/inset_black", 322, 194),
    FOCUSED("sprites/ui/inset_focused", 322, 194),
    ENERGY("sprites/ui/energy_bar", 16, 16),
    SLOT("sprites/ui/slot", 18, 18),
    INFO("sprites/ui/slot_info", 28, 28),
    WARN("sprites/ui/slot_warn", 28, 28),
    COMPUTER("sprites/computer/mainboard", 103, 81),
    ROBOT("sprites/robot/mainboard", 103, 81),
    SELECTION("sprites/robot/selection", 18, 270),
    POWER("widget/power_button", 42, 14),
    INPUT("widget/input_button", 42, 14),
    INVENTORY("widget/inventory_button", 28, 14),
    CONFIG("widget/config_button", 28, 14),
    CONFIRM("widget/confirm_button", 27, 14),
    CANCEL("widget/cancel_button", 27, 14),
    BUTTON("widget/generic_button", 80, 40),
    CPU("icon/cpu", 16, 16),
    MEMORY("icon/memory", 16, 16),
    HDD("icon/hard_drive", 16, 16),
    FLASH("icon/flash_memory", 16, 16),
    FLOPPY("icon/floppy", 16, 16),
    CARD("icon/card", 16, 16),
    TOOL("icon/tool", 16, 16),
    MODULE("icon/robot_module", 16, 16);

    private final ResourceLocation texture;
    private final int width;
    private final int height;

    GuiSprite(String name, int width, int height) {
        texture = new ResourceLocation(OC2.MOD_ID, "textures/gui/" + name + ".png");
        this.width = width;
        this.height = height;
    }

    static GuiSprite socket(String type) {
        return switch (type) {
            case "cpu" -> CPU;
            case "memory" -> MEMORY;
            case "hard_drive" -> HDD;
            case "flash_memory" -> FLASH;
            case "floppy" -> FLOPPY;
            case "robot_module" -> MODULE;
            default -> CARD;
        };
    }

    void draw(int x, int y) {
        region(x, y, 0, 0, width, height);
    }

    void region(int x, int y, int u, int v, int w, int h) {
        bind();
        Gui.func_146110_a(x, y, u, v, w, h, width, height);
    }

    void toggle(int x, int y, boolean pressed, boolean on) {
        // The left frame contains just the illuminated glyph. Layer it over the normal or inset bezel.
        region(x, y, pressed ? 29 : 15, 1, 12, 12);
        if (!on) GL11.glColor4f(0.61F, 0.53F, 0.47F, 1);
        Gui.func_146110_a(x, y, 1, 1, 12, 12, width, height);
        GL11.glColor4f(1, 1, 1, 1);
    }

    void frame(int x, int y, int w, int h, int border) {
        if (w == width && h == height) {
            draw(x, y);
            return;
        }
        bind();
        int end = this == TOOLBAR ? 2 : border;
        for (int i = 0; i < 3; i++) {
            int sx = i == 0 ? 0 : i == 1 ? border : width - end;
            int sw = i == 0 ? border : i == 1 ? width - border - end : end;
            int dx = i == 0 ? 0 : i == 1 ? border : w - end;
            int dw = i == 0 ? border : i == 1 ? w - border - end : end;
            for (int j = 0; j < 3; j++) {
                int sy = j == 0 ? 0 : j == 1 ? border : height - end;
                int sh = j == 0 ? border : j == 1 ? height - border - end : end;
                int dy = j == 0 ? 0 : j == 1 ? border : h - end;
                int dh = j == 0 ? border : j == 1 ? h - border - end : end;
                if (dw > 0 && dh > 0) Gui.func_152125_a(x + dx, y + dy, sx, sy, sw, sh, dw, dh, width, height);
            }
        }
    }

    private void bind() {
        GL11.glColor4f(1, 1, 1, 1);
        Minecraft.getMinecraft()
            .getTextureManager()
            .bindTexture(texture);
    }
}
