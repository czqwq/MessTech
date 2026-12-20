/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import java.util.BitSet;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.client.projector.KeyboardMap;
import li.cil.oc2.gui.MachineContainer;

/** Transparent projector input. Right-click is reserved for leaving, so guests can receive Escape. */
@SideOnly(Side.CLIENT)
final class KeyboardScreen extends GuiContainer {

    private final MachineContainer session;
    private final BitSet pressed = new BitSet();
    private boolean grabbed;

    KeyboardScreen(MachineContainer session) {
        super(session);
        this.session = session;
    }

    @Override
    public void initGui() {
        xSize = width;
        ySize = height;
        super.initGui();
        if (Display.isActive()) grabMouse();
    }

    private void grabMouse() {
        if (!Mouse.isGrabbed()) {
            mc.mouseHelper.grabMouseCursor();
            grabbed = Mouse.isGrabbed();
        }
    }

    private void releaseInput() {
        if (grabbed) {
            mc.mouseHelper.ungrabMouseCursor();
            grabbed = false;
        }
        if (mc.thePlayer != null && mc.thePlayer.openContainer == session
            && mc.getNetHandler() != null
            && mc.getNetHandler()
                .getNetworkManager()
                .isChannelOpen()) {
            for (int code = pressed.nextSetBit(0); code >= 0; code = pressed.nextSetBit(code + 1)) {
                session.key(code, false);
            }
        }
        pressed.clear();
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (mc.currentScreen != this) return;
        if (Display.isActive()) grabMouse();
        else releaseInput();
    }

    @Override
    public void handleKeyboardInput() {
        if (!session.ready() || !Display.isActive()) return;
        int code = KeyboardMap.toLinux(Keyboard.getEventKey());
        boolean down = Keyboard.getEventKeyState();
        if (code <= 0 || pressed.get(code) == down) return;
        pressed.set(code, down);
        session.key(code, down);
    }

    @Override
    public void handleMouseInput() {
        if (Mouse.getEventButton() == 1 && Mouse.getEventButtonState()) {
            mc.thePlayer.closeScreen();
            return;
        }
        if (!Display.isActive()) return;
        // A GuiScreen owns the mouse in 1.7.10. Apply look motion without forwarding movement or attack input.
        float speed = mc.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        speed = speed * speed * speed * 8;
        mc.thePlayer
            .setAngles(Mouse.getEventDX() * speed, Mouse.getEventDY() * speed * (mc.gameSettings.invertMouse ? -1 : 1));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawGuiContainerBackgroundLayer(partialTicks, mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        int color = session.connected() ? 0xC08AC1E9 : 0xC0FFB63F;
        drawRect(3, 3, width - 3, 5, color);
        drawRect(3, 5, 5, height - 5, color);
        drawRect(width - 5, 5, width - 3, height - 5, color);
        drawRect(3, height - 5, width - 3, height - 3, color);
        String help = I18n.format("gui.oc2.keyboard.close_info");
        if (!session.connected()) {
            String key = session.ready() ? "gui.oc2.keyboard.disconnected" : "gui.oc2.machine.connecting";
            help = I18n.format(key) + "  " + help;
        }
        drawCenteredString(fontRendererObj, help, width / 2, 10, 0xFFFFFF);
    }

    @Override
    public void onGuiClosed() {
        releaseInput();
        super.onGuiClosed();
    }
}
