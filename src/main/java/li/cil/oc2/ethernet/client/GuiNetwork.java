/* SPDX-License-Identifier: MIT */

package li.cil.oc2.ethernet.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.ethernet.NetworkContainer;
import li.cil.oc2.ethernet.NetworkDevices;

/** Network configuration and pairing. Uses vanilla window IDs and button packets. */
@SideOnly(Side.CLIENT)
public final class GuiNetwork extends GuiContainer {

    private static final String[] SIDES = { "down", "up", "back", "front", "left", "right" };
    private static final int FOREGROUND = 0xeeeeee;
    private static final int MUTED = 0xabb7c4;
    private static final int ACCENT = 0xff70bcf8;
    private static final int LINKED = 0xff8ad3a4;

    private final NetworkContainer menu;
    private int selected = -1;

    public GuiNetwork(EntityPlayer player, int slot) {
        super(new NetworkContainer(player, slot));
        menu = (NetworkContainer) inventorySlots;
        xSize = 224;
        ySize = 190;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (menu.isNic()) {
            for (int i = 0; i < SIDES.length; i++) {
                buttonList.add(new NetworkButton(i, guiLeft + 11 + i % 2 * 103, guiTop + 29 + i / 2 * 21));
            }
        } else {
            buttonList.add(new NetworkButton(NetworkContainer.LINK, guiLeft + 62, guiTop + 67));
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        if (!menu.canLink(selected)) selected = -1;
        int mask = NetworkDevices.sides(menu.held());
        for (Object value : buttonList) {
            if (!(value instanceof NetworkButton button)) continue;
            if (button.id == NetworkContainer.LINK) {
                button.enabled = selected >= 0;
                button.active = menu.paired(selected);
                button.displayString = text(button.active ? "gui.oc2.network.relink" : "gui.oc2.network_tunnel.link");
            } else {
                button.active = (mask & 1 << button.id) != 0;
                button.displayString = text("gui.oc2.network." + SIDES[button.id]) + "  "
                    + text("gui.oc2.sided_device.connectivity." + (button.active ? "enabled" : "disabled"));
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (!menu.isNic() && button == 0) {
            for (Object value : menu.inventorySlots) {
                Slot slot = (Slot) value;
                int dx = x - guiLeft - slot.xDisplayPosition;
                int dy = y - guiTop - slot.yDisplayPosition;
                if (dx >= 0 && dx < 16 && dy >= 0 && dy < 16) {
                    selected = menu.canLink(slot.getSlotIndex()) ? slot.getSlotIndex() : -1;
                    return;
                }
            }
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == NetworkContainer.LINK && !menu.canLink(selected)) return;
        int action = button.id == NetworkContainer.LINK ? NetworkContainer.LINK + selected : button.id;
        mc.playerController.sendEnchantPacket(menu.windowId, action);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        int left = guiLeft;
        int top = guiTop;
        drawRect(left, top, left + xSize, top + ySize, 0xff111316);
        drawRect(left + 1, top + 1, left + xSize - 1, top + ySize - 1, 0xff42454b);
        drawRect(left + 2, top + 2, left + xSize - 2, top + ySize - 2, 0xff232323);
        drawRect(left + 9, top + 94, left + xSize - 9, top + 95, 0xff414449);
        for (Object value : menu.inventorySlots) {
            Slot slot = (Slot) value;
            int index = slot.getSlotIndex();
            int sx = left + slot.xDisplayPosition;
            int sy = top + slot.yDisplayPosition;
            int border = 0xff121212;
            if (index == menu.heldSlot()) border = ACCENT;
            else if (index == selected || menu.paired(index)) border = LINKED;
            else if (menu.canLink(index)) border = 0xff66878e;
            drawRect(sx - 1, sy - 1, sx + 17, sy + 17, border);
            drawRect(sx, sy, sx + 16, sy + 16, index == selected ? 0xff25473a : 0xff303030);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        ItemStack stack = menu.held();
        if (stack == null) return;
        centered(stack.getDisplayName(), 8, FOREGROUND);
        if (menu.isNic()) {
            centered(text("gui.oc2.network.side_hint"), 18, MUTED);
        } else {
            centered(text("gui.oc2.network.pick"), 25, MUTED);
            centered(text("gui.oc2.network.replace"), 37, MUTED);
            boolean paired = menu.paired(selected);
            centered(
                paired ? text("gui.oc2.network.paired") : NetworkDevices.tooltip(stack),
                53,
                paired ? LINKED : ACCENT);
        }
    }

    private void centered(String text, int y, int color) {
        String label = fontRendererObj.trimStringToWidth(text, xSize - 10);
        fontRendererObj.drawString(label, (xSize - fontRendererObj.getStringWidth(label)) / 2, y, color);
    }

    private static String text(String key) {
        return StatCollector.translateToLocal(key);
    }

}
