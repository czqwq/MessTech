/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.client.filecard.TransferOverlay;
import li.cil.oc2.client.terminal.TerminalInput;
import li.cil.oc2.client.terminal.TerminalRenderer;
import li.cil.oc2.gui.MachineContainer;

/** Machine and serial consoles share ANSI input. No GuiContainer hotbar or inventory-key actions here. */
@SideOnly(Side.CLIENT)
final class TerminalScreen extends MachineGui {

    private final TerminalInput.Pointer pointer = new TerminalInput.Pointer();
    private final TerminalInput.Text textInput = new TerminalInput.Text();
    private TerminalLayout layout;
    private int screenX, screenY;
    private GuiTextField address;
    private TerminalSettings settings;
    private boolean repeatEnabled;
    private boolean initialized;
    private boolean pendingSettings;

    TerminalScreen(MachineContainer session, boolean openConfiguration) {
        super(session);
        pendingSettings = openConfiguration;
    }

    @Override
    public void initGui() {
        layout = new TerminalLayout(width, height);
        horizontal = layout.horizontal;
        xSize = layout.width;
        ySize = layout.height;
        super.initGui();
        screenX = guiLeft + layout.gridX;
        screenY = guiTop + layout.gridY;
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
        return active() && capture() && inside(x, y, screenX, screenY, layout.gridWidth, layout.gridHeight);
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
        int screenWidth = layout.gridWidth;
        int screenHeight = layout.gridHeight;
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
        if (!Display.isActive()) return;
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
        if (TransferOverlay.key(session, typed, key)) {
            releasePointer();
            return;
        }
        if (address != null) {
            if (key == Keyboard.KEY_ESCAPE) address = null;
            else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) applySettings();
            else if (key == Keyboard.KEY_TAB) settings.cycle(isShiftKeyDown() ? -1 : 1);
            else address.textboxKeyTyped(typed, key);
            return;
        }
        if (key == Keyboard.KEY_ESCAPE && !focused(
            Mouse.getX() * width / mc.displayWidth,
            height - 1 - Mouse.getY() * height / mc.displayHeight)) {
            releasePointer();
            mc.thePlayer.closeScreen();
        } else if (active()) {
            session.input(textInput.type(session.terminal, typed, key));
        }
    }

    @Override
    public void handleMouseInput() {
        if (pendingSettings || !Display.isActive()) return;
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - 1 - Mouse.getEventY() * height / mc.displayHeight;
        int button = Mouse.getEventButton();
        int wheel = Mouse.getEventDWheel();
        boolean pressed = Mouse.getEventButtonState();
        if (TransferOverlay.active(session)) {
            releasePointer();
            if (wheel != 0) TransferOverlay.wheel(session, wheel);
            if (pressed) TransferOverlay.click(session, x, y, button);
            return;
        }
        if (address != null) {
            if (pressed) clickSettings(x, y, button);
            return;
        }
        if (pressed && !focused(x, y)) {
            releasePointer();
            if (clickToolbar(x, y, button)) return;
        }
        if (!active()) return;
        int column = layout.column(x - guiLeft);
        int row = layout.row(y - guiTop);
        if (wheel != 0 && inside(x, y, screenX, screenY, layout.gridWidth, layout.gridHeight)) {
            if (capture()) session.input(TerminalInput.wheel(session.terminal, wheel, column, row));
            else if (!session.terminal.isAltBufferActive()) session.terminal.scrollBy(wheel > 0 ? 3 : -3);
        }
        if (button < 0 || button > 2 || pressed && !focused(x, y)) return;
        session.input(pointer.button(session.terminal, button, pressed, column, row));
    }

    @Override
    void openSettings() {
        // Keep the existing server session alive while editing the serial link.
        settings = new TerminalSettings(session.address(), session.baudRate());
        makeAddressField(Integer.toString(session.address()));
    }

    private void makeAddressField(String value) {
        address = new GuiTextField(fontRendererObj, width / 2 + 4, height / 2 - 28, 80, 18);
        address.setMaxStringLength(3);
        address.setText(value);
        address.setFocused(true);
        address.setSelectionPos(0);
    }

    private int editedAddress() {
        return settings.address(address.getText(), session.address());
    }

    private void applySettings() {
        int value = editedAddress();
        if (value < 0) return;
        int rate = settings.baudRate(session.baudRate());
        if (value != session.address() || rate != session.baudRate()) session.configure(value, rate);
        address = null;
    }

    private void clickSettings(int x, int y, int button) {
        int cx = width / 2, cy = height / 2;
        if ((button == 0 || button == 1) && inside(x, y, cx + 4, cy - 4, 80, 20)) settings.cycle(button == 1 ? -1 : 1);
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
        boolean valid = editedAddress() >= 0;
        address.setTextColor(valid ? 0xDEDEDE : 0xFFA142);
        address.drawTextBox();
        boolean overRate = inside(x, y, cx + 4, cy - 4, 80, 20);
        GuiSprite.BUTTON.region(cx + 4, cy - 4, 0, overRate ? 20 : 0, 80, 20);
        drawCenteredString(fontRendererObj, Integer.toString(settings.baudRate()), cx + 44, cy + 2, 0xFFFFFF);
        boolean cancel = inside(x, y, cx + 46, cy + 25, 16, 16);
        boolean apply = inside(x, y, cx + 68, cy + 25, 16, 16);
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
        if (mc.currentScreen != this) return;
        if (address != null) address.updateCursorCounter();
        if (!active() || !capture()
            || pendingSettings
            || address != null
            || !Display.isActive()
            || TransferOverlay.active(session)) {
            releasePointer();
            return;
        }
        // Sample at most one drag/motion event per tick. High-polling mice must not starve key and release packets.
        int x = Mouse.getX() * width / mc.displayWidth;
        int y = height - 1 - Mouse.getY() * height / mc.displayHeight;
        if (focused(x, y))
            session.input(pointer.motion(session.terminal, layout.column(x - guiLeft), layout.row(y - guiTop)));
    }

    private void releasePointer() {
        session.input(pointer.release(session.terminal));
    }

    @Override
    public void onGuiClosed() {
        if (mc.getNetHandler() != null && mc.getNetHandler()
            .getNetworkManager()
            .isChannelOpen()) releasePointer();
        TransferOverlay.close(session);
        if (initialized) Keyboard.enableRepeatEvents(repeatEnabled);
        super.onGuiClosed();
    }
}
