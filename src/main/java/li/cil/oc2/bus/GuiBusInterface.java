/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.block.DeviceTile;

@SideOnly(Side.CLIENT)
final class GuiBusInterface extends GuiScreen {

    private final DeviceTile cable;
    private final ForgeDirection side;
    private final UUID port;
    private GuiTextField input;
    private GuiButton save;
    private int lifetime;

    private GuiBusInterface(DeviceTile cable, ForgeDirection side) {
        this.cable = cable;
        this.side = side;
        port = BusCable.portId(cable, side);
    }

    static void show(DeviceTile cable, ForgeDirection side) {
        Minecraft.getMinecraft()
            .displayGuiScreen(new GuiBusInterface(cable, side));
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        String old = input == null ? BusCable.name(cable, side) : input.getText();
        int x = width / 2, y = height / 2;
        input = new GuiTextField(fontRendererObj, x - 100, y - 15, 200, 18);
        input.setMaxStringLength(BusLabel.LIMIT);
        input.setText(old);
        input.setCanLoseFocus(false);
        input.setFocused(true);
        save = new GuiButton(0, x - 101, y + 23, 99, 20, I18n.format("tooltip.oc2.confirm"));
        save.enabled = BusLabel.valid(old);
        buttonList.add(save);
        buttonList.add(new GuiButton(1, x + 2, y + 23, 99, 20, I18n.format("tooltip.oc2.cancel")));
    }

    @Override
    public void updateScreen() {
        input.updateCursorCounter();
        if (mc.thePlayer == null || mc.theWorld != cable.getWorldObj()
            || cable.isInvalid()
            || ++lifetime > 6000
            || (BusCable.interfaces(cable) & side.flag) == 0
            || !port.equals(BusCable.portId(cable, side))
            || mc.thePlayer.getDistanceSq(cable.xCoord + 0.5, cable.yCoord + 0.5, cable.zCoord + 0.5) > 64) {
            mc.displayGuiScreen(null);
        }
    }

    @Override
    protected void keyTyped(char ch, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(null);
        } else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (save.enabled) actionPerformed(save);
        } else {
            input.textboxKeyTyped(ch, key);
            save.enabled = BusLabel.valid(input.getText());
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        input.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == save) BusLabel.send(port, side, input.getText());
        mc.displayGuiScreen(null);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        int x = width / 2, y = height / 2;
        drawRect(x - 111, y - 48, x + 111, y + 53, 0xFF151B1D);
        drawRect(x - 111, y - 48, x + 111, y - 46, 0xFF5EBDAE);
        drawString(fontRendererObj, I18n.format("gui.oc2.bus_interface.name"), x - 101, y - 34, 0xFFF0F4EF);
        input.drawTextBox();
        drawString(
            fontRendererObj,
            I18n.format("gui.oc2.bus_interface.ascii"),
            x - 101,
            y + 9,
            save.enabled ? 0xFF9EABA9 : 0xFFFF827A);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
