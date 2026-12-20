/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.serial;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.ethernet.client.NetworkButton;
import li.cil.oc2.serial.SerialContainer;
import li.cil.oc2.serial.SerialFrame;

/** Match the network card's side controls and add a validated software address. */
@SideOnly(Side.CLIENT)
public final class GuiSerialCard extends GuiContainer {

    private static final String[] SIDES = { "down", "up", "back", "front", "left", "right" };
    private static final int DONE = 6;

    private final SerialContainer menu;
    private GuiTextField address;
    private NetworkButton done;
    private boolean edited;

    public GuiSerialCard(EntityPlayer player, int slot) {
        super(new SerialContainer(player, slot));
        menu = (SerialContainer) inventorySlots;
        xSize = 224;
        ySize = 150;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        buttonList.clear();
        String oldValue = edited && address != null ? address.getText() : Integer.toString(menu.address());
        address = new GuiTextField(fontRendererObj, guiLeft + 119, guiTop + 35, 91, 14);
        address.setMaxStringLength(3);
        address.setText(oldValue);
        for (int i = 0; i < SIDES.length; i++) {
            buttonList.add(new NetworkButton(i, guiLeft + 11 + i % 2 * 103, guiTop + 60 + i / 2 * 21));
        }
        done = new NetworkButton(DONE, guiLeft + 11, guiTop + 124, 202, 18, text("gui.done"));
        buttonList.add(done);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        address.updateCursorCounter();
        if (!edited && !address.isFocused()
            && !address.getText()
                .equals(Integer.toString(menu.address()))) {
            address.setText(Integer.toString(menu.address()));
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        int mask = menu.sideMask();
        for (Object value : buttonList) {
            if (!(value instanceof NetworkButton button) || button.id < 0 || button.id >= SIDES.length) continue;
            button.active = (mask & 1 << button.id) != 0;
            button.displayString = text("gui.oc2.network." + SIDES[button.id]) + "  "
                + text("gui.oc2.sided_device.connectivity." + (button.active ? "enabled" : "disabled"));
        }
        done.enabled = selectedAddress() >= 0;
        address.setTextColor(done.enabled ? 0x8AD3A4 : 0xFF7777);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        int left = guiLeft;
        int top = guiTop;
        drawRect(left, top, left + xSize, top + ySize, 0xFF111316);
        drawRect(left + 1, top + 1, left + xSize - 1, top + ySize - 1, 0xFF42454B);
        drawRect(left + 2, top + 2, left + xSize - 2, top + ySize - 2, 0xFF232323);
        drawRect(left + 9, top + 8, left + 27, top + 26, 0xFF70BCF8);
        drawRect(left + 10, top + 9, left + 26, top + 25, 0xFF303030);
        drawRect(left + 9, top + 54, left + xSize - 9, top + 55, 0xFF414449);
        address.drawTextBox();
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRendererObj.drawString(text("item.oc2.serial_interface_card"), 33, 8, 0xEEEEEE);
        fontRendererObj
            .drawString(fontRendererObj.trimStringToWidth(text("gui.oc2.network.side_hint"), 183), 33, 19, 0xABB7C4);
        fontRendererObj.drawString(text("gui.oc2.serial_interface_card.address") + " (0–254)", 11, 38, 0xEEEEEE);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        address.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void keyTyped(char character, int code) {
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            applyAndClose();
        } else if (code != Keyboard.KEY_ESCAPE && address.isFocused()) {
            if (address.textboxKeyTyped(character, code)) edited = true;
        } else {
            super.keyTyped(character, code);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == done) applyAndClose();
        else if (button.id >= 0 && button.id < SIDES.length)
            mc.playerController.sendEnchantPacket(menu.windowId, button.id);
    }

    private void applyAndClose() {
        int value = selectedAddress();
        if (value < 0) return;
        if (edited && value != menu.address()) {
            mc.playerController.sendEnchantPacket(menu.windowId, SerialContainer.ADDRESS_HIGH + (value >>> 4));
            mc.playerController.sendEnchantPacket(menu.windowId, SerialContainer.ADDRESS_LOW + (value & 15));
        }
        mc.thePlayer.closeScreen();
    }

    private int selectedAddress() {
        String value = address.getText();
        if (value.isEmpty()) return -1;
        int result = 0;
        for (int i = 0; i < value.length(); i++) {
            char digit = value.charAt(i);
            if (digit < '0' || digit > '9') return -1;
            result = 10 * result + digit - '0';
        }
        return result <= SerialFrame.MAX_ADDRESS ? result : -1;
    }

    private static String text(String key) {
        return StatCollector.translateToLocal(key);
    }
}
