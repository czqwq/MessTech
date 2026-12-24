/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.client.filecard.TransferOverlay;
import li.cil.oc2.client.projector.KeyboardMap;
import li.cil.oc2.gui.MachineContainer;

/** Transparent projector input. Right-click is reserved for leaving, so guests can receive Escape. */
@SideOnly(Side.CLIENT)
final class KeyboardScreen extends GuiContainer {

    private final MachineContainer session;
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
        if (Display.isActive() && !overlay()) grabMouse();
    }

    private void grabMouse() {
        if (!Mouse.isGrabbed()) mc.mouseHelper.grabMouseCursor();
        grabbed = Mouse.isGrabbed();
    }

    private boolean overlay() {
        if (!TransferOverlay.active(session)) return false;
        if (grabbed) releaseInput();
        return true;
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
            session.releaseInputKeys();
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (mc.currentScreen != this) return;
        if (overlay()) return;
        if (Display.isActive()) grabMouse();
        else releaseInput();
    }

    @Override
    public void handleKeyboardInput() {
        if (!Display.isActive()) {
            releaseInput();
            return;
        }
        if (overlay()) {
            if (Keyboard.getEventKeyState() || Keyboard.getEventKey() == Keyboard.KEY_NONE) {
                TransferOverlay.key(session, Keyboard.getEventCharacter(), Keyboard.getEventKey());
            }
            return;
        }
        if (!grabbed || !session.ready() || Keyboard.isRepeatEvent()) return;
        int code = KeyboardMap.toLinux(Keyboard.getEventKey());
        boolean down = Keyboard.getEventKeyState();
        if (code <= 0 || down && !session.connected()) return;
        session.key(code, down);
        // A held modded item can react to EntityPlayer.swingItem via Forge. Only animate an empty hand.
        if (down && mc.thePlayer.getHeldItem() == null
            && mc.thePlayer.getRNG()
                .nextFloat() >= 0.8F) {
            mc.thePlayer.swingItem();
        }
    }

    @Override
    public void handleMouseInput() {
        if (!Display.isActive()) {
            releaseInput();
            return;
        }
        if (overlay()) {
            int wheel = Mouse.getEventDWheel();
            if (wheel != 0) TransferOverlay.wheel(session, wheel);
            if (Mouse.getEventButtonState()) {
                int x = Mouse.getEventX() * width / mc.displayWidth;
                int y = height - 1 - Mouse.getEventY() * height / mc.displayHeight;
                TransferOverlay.click(session, x, y, Mouse.getEventButton());
            }
            return;
        }
        if (Mouse.getEventButton() == 1 && Mouse.getEventButtonState()) {
            mc.thePlayer.closeScreen();
            return;
        }
        if (!grabbed) return;
        // A GuiScreen owns the mouse in 1.7.10. Apply look motion without forwarding movement or attack input.
        float speed = mc.gameSettings.mouseSensitivity * 0.6F + 0.2F;
        speed = speed * speed * speed * 8;
        mc.thePlayer
            .setAngles(Mouse.getEventDX() * speed, Mouse.getEventDY() * speed * (mc.gameSettings.invertMouse ? -1 : 1));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            if (overlay()) TransferOverlay.draw(session, mouseX, mouseY, width, height);
            else drawGuiContainerBackgroundLayer(partialTicks, mouseX, mouseY);
        } finally {
            GL11.glPopAttrib();
        }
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
        TransferOverlay.close(session);
        releaseInput();
        super.onGuiClosed();
    }
}
