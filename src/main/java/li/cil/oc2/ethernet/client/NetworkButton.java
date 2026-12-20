/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The same connection indicator is used by Ethernet and serial side selectors. */
@SideOnly(Side.CLIENT)
public final class NetworkButton extends GuiButton {

    public boolean active;

    public NetworkButton(int id, int x, int y) {
        this(id, x, y, 99, 19, "");
    }

    public NetworkButton(int id, int x, int y, int width, int height, String label) {
        super(id, x, y, width, height, label);
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!visible) return;
        int x = xPosition;
        int y = yPosition;
        boolean hover = enabled && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        drawRect(x, y, x + width, y + height, hover ? 0xff70bcf8 : 0xff131313);
        drawRect(x + 1, y + 1, x + width - 1, y + height - 1, hover ? 0xff30445b : 0xff292929);
        if (active) drawRect(x + 2, y + 3, x + 4, y + height - 3, 0xff8ad3a4);
        String label = mc.fontRenderer.trimStringToWidth(displayString, width - 10);
        int color = !enabled ? 0x686b70 : active ? 0x8ad3a4 : hover ? 0xeeeeee : 0xabb7c4;
        drawCenteredString(mc.fontRenderer, label, x + width / 2, y + (height - 8) / 2, color);
    }
}
