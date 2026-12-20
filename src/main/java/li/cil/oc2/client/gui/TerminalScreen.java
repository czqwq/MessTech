/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.client.filecard.TransferOverlay;
import li.cil.oc2.client.terminal.TerminalInput;
import li.cil.oc2.client.terminal.TerminalRenderer;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.terminal.Terminal;

/** Machine and serial consoles share ANSI input. No GuiContainer hotbar or inventory-key actions here. */
@SideOnly(Side.CLIENT)
final class TerminalScreen extends MachineGui {

    private static final int[] BAUD_RATES = { 300, 1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200 };

    private int screenX, screenY, screenWidth, screenHeight;
    private int mouseButtons;
    private GuiTextField address;
    private int rateIndex;
    private boolean repeatEnabled;
    private boolean initialized;
    private boolean pendingSettings;

    TerminalScreen(MachineContainer session, boolean openConfiguration) {
        super(session);
        pendingSettings = openConfiguration;
    }

    @Override
    public void initGui() {
        // Prefer integer glyph sizes. At the smallest normal MC resolution keep the full 320px text area.
        int scale = Math.max(1, Math.min(2, Math.min((width - 35) / 320, (height - 16) / 192)));
        screenWidth = Math.max(1, Math.min(320 * scale, width));
        horizontal = width < screenWidth + 35;
        screenHeight = Math.max(1, Math.min(192 * scale, height - (horizontal ? 35 : 16)));
        xSize = screenWidth + 16 + (horizontal ? 0 : 19);
        ySize = screenHeight + 16 + (horizontal ? 19 : 0);
        super.initGui();
        screenX = guiLeft + (horizontal ? 0 : 19) + 8;
        screenY = guiTop + 8;
        if (!initialized) {
            repeatEnabled = Keyboard.areRepeatEventsEnabled();
            Keyboard.enableRepeatEvents(true);
            initialized = true;
        }
        if (address != null) makeAddressField(address.getText());
    }

    private boolean active() {
        return session.ready() && (remote || session.running());
    }

    private boolean focused(int x, int y) {
        return active() && capture() && inside(x, y, screenX, screenY, screenWidth, screenHeight);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        // A wrench opens the same session. Wait for its actual address and baud rate before populating the editor.
        if (pendingSettings && session.ready()) {
            pendingSettings = false;
            openSettings();
        }
        drawDefaultBackground();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            drawGuiContainerBackgroundLayer(partialTicks, mouseX, mouseY);
            if (TransferOverlay.active(session)) {
                TransferOverlay.draw(session, mouseX, mouseY, width, height);
            } else if (address != null) {
                drawSettings(mouseX, mouseY);
            } else {
                toolbarTip(mouseX, mouseY);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GuiSprite.PANEL.frame(screenX - 8, screenY - 8, screenWidth + 16, screenHeight + 16, 8);
        GuiSprite.BLACK.frame(screenX - 1, screenY - 1, screenWidth + 2, screenHeight + 2, 1);
        drawToolbar(mouseX, mouseY);
        if (active()) {
            TerminalRenderer.draw(session.terminal, screenX, screenY, screenWidth, screenHeight);
            if (focused(mouseX, mouseY) && address == null && !TransferOverlay.active(session)) {
                GuiSprite.FOCUSED.frame(screenX - 1, screenY - 1, screenWidth + 2, screenHeight + 2, 1);
            }
            if (remote && !session.connected() && session.terminal.getScrollOffset() == 0) {
                drawCenteredString(fontRendererObj, status(), screenX + screenWidth / 2, screenY + 4, statusColor());
            }
        } else {
            drawCenteredString(
                fontRendererObj,
                status(),
                screenX + screenWidth / 2,
                screenY + (screenHeight - fontRendererObj.FONT_HEIGHT) / 2,
                statusColor());
        }
    }

    @Override
    public void handleKeyboardInput() {
        // Do not let a terminal event also trigger MC's F-key shortcuts while capturing input.
        int key = Keyboard.getEventKey();
        char typed = Keyboard.getEventCharacter();
        // LWJGL 2 emits committed IME characters without a physical key-down event.
        if (Keyboard.getEventKeyState() || (key == Keyboard.KEY_NONE && !Character.isISOControl(typed))) {
            keyTyped(typed, key);
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (pendingSettings) {
            if (key == Keyboard.KEY_ESCAPE) mc.thePlayer.closeScreen();
            return;
        }
        if (TransferOverlay.key(session, typed, key)) return;
        if (address != null) {
            if (key == Keyboard.KEY_ESCAPE) address = null;
            else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) applySettings();
            else if (key == Keyboard.KEY_TAB) changeRate(isShiftKeyDown() ? -1 : 1);
            else address.textboxKeyTyped(typed, key);
            return;
        }
        if (key == Keyboard.KEY_ESCAPE && !focused(
            Mouse.getX() * width / mc.displayWidth,
            height - 1 - Mouse.getY() * height / mc.displayHeight)) {
            mc.thePlayer.closeScreen();
        } else if (active()) {
            session.input(TerminalInput.key(session.terminal, typed, key));
        }
    }

    @Override
    public void handleMouseInput() {
        if (pendingSettings) return;
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - 1 - Mouse.getEventY() * height / mc.displayHeight;
        int button = Mouse.getEventButton();
        int wheel = Mouse.getEventDWheel();
        boolean pressed = Mouse.getEventButtonState();
        if (TransferOverlay.active(session)) {
            if (wheel != 0) TransferOverlay.wheel(session, wheel);
            if (pressed) TransferOverlay.click(session, x, y, button);
            mouseButtons = 0;
            return;
        }
        if (address != null) {
            if (pressed) clickSettings(x, y, button);
            return;
        }
        if (pressed && clickToolbar(x, y, button)) return;
        if (!active()) return;
        int column = Math.max(0, Math.min(Terminal.WIDTH - 1, (x - screenX) * Terminal.WIDTH / screenWidth));
        int row = Math.max(0, Math.min(Terminal.HEIGHT - 1, (y - screenY) * Terminal.HEIGHT / screenHeight));
        if (wheel != 0 && inside(x, y, screenX, screenY, screenWidth, screenHeight)) {
            if (capture()) session.input(TerminalInput.wheel(session.terminal, wheel, column, row));
            else if (!session.terminal.isAltBufferActive()) session.terminal.scrollBy(wheel > 0 ? 3 : -3);
        }
        if (button < 0 || button > 2) return;
        int mask = 1 << button;
        if (pressed && focused(x, y)) mouseButtons |= mask;
        else if (!pressed && (mouseButtons & mask) != 0) mouseButtons &= ~mask;
        else return;
        session.input(TerminalInput.mouse(session.terminal, button, pressed, column, row));
    }

    @Override
    void openSettings() {
        // Keep the existing server session alive while editing the serial link.
        makeAddressField(Integer.toString(session.address()));
        rateIndex = 0;
        for (int i = 1; i < BAUD_RATES.length; i++) {
            if (Math.abs(BAUD_RATES[i] - session.baudRate()) < Math.abs(BAUD_RATES[rateIndex] - session.baudRate())) {
                rateIndex = i;
            }
        }
    }

    private void makeAddressField(String value) {
        address = new GuiTextField(fontRendererObj, width / 2 + 4, height / 2 - 28, 80, 18);
        address.setMaxStringLength(3);
        address.setText(value);
        address.setFocused(true);
        address.setSelectionPos(0);
    }

    private int editedAddress() {
        String s = address.getText();
        if (s.isEmpty()) return -1;
        int result = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            result = result * 10 + c - '0';
        }
        return result <= 254 ? result : -1;
    }

    private void changeRate(int delta) {
        rateIndex = Math.floorMod(rateIndex + delta, BAUD_RATES.length);
    }

    private void applySettings() {
        int value = editedAddress();
        if (value < 0) return;
        session.configure(value, BAUD_RATES[rateIndex]);
        address = null;
    }

    private void clickSettings(int x, int y, int button) {
        int cx = width / 2, cy = height / 2;
        if (inside(x, y, cx + 4, cy - 4, 80, 20)) changeRate(button == 1 ? -1 : 1);
        else if (button == 0 && inside(x, y, cx + 68, cy + 25, 16, 16)) applySettings();
        else if (button == 0 && inside(x, y, cx + 46, cy + 25, 16, 16)) address = null;
        else address.mouseClicked(x, y, button);
    }

    private void drawSettings(int x, int y) {
        int cx = width / 2, cy = height / 2;
        drawRect(0, 0, width, height, 0xAC000000);
        GuiSprite.PANEL.frame(cx - 94, cy - 54, 188, 106, 8);
        fontRendererObj.drawString(text("gui.oc2.open_configuration.capt"), cx - 84, cy - 44, 0x9CC6E7);
        fontRendererObj.drawString(text("gui.oc2.terminal.address"), cx - 84, cy - 23, 0xDEDEDE);
        fontRendererObj.drawString(text("gui.oc2.terminal.baud_rate"), cx - 84, cy + 2, 0xDEDEDE);
        address.drawTextBox();
        boolean overRate = inside(x, y, cx + 4, cy - 4, 80, 20);
        GuiSprite.BUTTON.region(cx + 4, cy - 4, 0, overRate ? 20 : 0, 80, 20);
        drawCenteredString(fontRendererObj, Integer.toString(BAUD_RATES[rateIndex]), cx + 44, cy + 2, 0xFFFFFF);
        boolean cancel = inside(x, y, cx + 46, cy + 25, 16, 16);
        boolean apply = inside(x, y, cx + 68, cy + 25, 16, 16);
        boolean valid = editedAddress() >= 0;
        GuiSprite.CANCEL.region(cx + 48, cy + 27, cancel ? 14 : 1, 1, 12, 12);
        GuiSprite.CONFIRM.region(cx + 70, cy + 27, apply && valid ? 14 : 1, 1, 12, 12);
        fontRendererObj
            .drawString(text("gui.oc2.terminal.address_range"), cx - 84, cy + 29, valid ? 0xAAAAAA : 0xFFA142);
        if (cancel) tip(x, y, text("tooltip.oc2.cancel"));
        else if (apply) tip(x, y, text("tooltip.oc2.confirm"));
        else if (overRate) tip(x, y, text("gui.oc2.terminal.rate_hint"));
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (address != null) address.updateCursorCounter();
    }

    @Override
    public void onGuiClosed() {
        TransferOverlay.close(session);
        if (initialized) Keyboard.enableRepeatEvents(repeatEnabled);
        super.onGuiClosed();
    }
}
