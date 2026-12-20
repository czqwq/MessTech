/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.inet;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.inet.GatewayContainer;
import li.cil.oc2.inet.InternetGateway;
import li.cil.oc2.inet.util.AddressParseException;
import li.cil.oc2.inet.util.InternetUtils;

@SideOnly(Side.CLIENT)
public final class GuiGateway extends GuiContainer {

    private static final String LANG = "gui.oc2.internet_gateway.";

    private final GatewayContainer container;
    private GuiTextField address;
    private GuiButton save;
    private boolean edited;
    private int waiting;
    private int retry;
    private String checked;
    private int parsed;

    private GuiGateway(GatewayContainer container) {
        super(container);
        this.container = container;
        xSize = 234;
        ySize = 142;
    }

    public static GuiGateway open(EntityPlayer player, World world, int x, int y, int z) {
        GatewayContainer container = GatewayContainer.open(player, world, x, y, z);
        return container == null ? null : new GuiGateway(container);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        String text = edited && address != null ? address.getText()
            : InternetUtils.ipv4AddressToString(container.address());
        address = new GuiTextField(fontRendererObj, guiLeft + 13, guiTop + 72, xSize - 26, 17);
        address.setMaxStringLength(15);
        address.setText(text);
        address.setFocused(true);
        save = new GuiButton(0, guiLeft + 12, guiTop + 111, 101, 20, I18n.format("gui.done"));
        buttonList.add(save);
        buttonList.add(new GuiButton(1, guiLeft + 121, guiTop + 111, 101, 20, I18n.format("gui.cancel")));
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        int result = container.takeResult();
        if (result == GatewayContainer.SAVED) {
            mc.thePlayer.closeScreen();
            return;
        }
        if (result == GatewayContainer.RETRY) {
            waiting = 0;
            retry = 20;
        }
        if (waiting > 0) waiting--;
        if (retry > 0) retry--;
        address.setEnabled(waiting == 0);
        if (!edited) {
            String value = InternetUtils.ipv4AddressToString(container.address());
            if (!address.getText()
                .equals(value)) address.setText(value);
        }
        address.updateCursorCounter();
    }

    private int parse() {
        String text = address.getText();
        if (text.equals(checked)) return parsed;
        checked = text;
        try {
            int value = InternetUtils.parseIpv4Address(text);
            parsed = InternetGateway.validAddress(value) ? value : 0;
        } catch (AddressParseException ignored) {
            parsed = 0;
        }
        return parsed;
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == save) {
            if (waiting > 0 || retry > 0) return;
            int value = parse();
            if (value == 0) return;
            if (value != container.address()) {
                waiting = 200;
                address.setEnabled(false);
                for (int i = 0; i < 8; ++i) {
                    int action = (i << 4) | ((value >>> ((7 - i) * 4)) & 15);
                    mc.playerController.sendEnchantPacket(container.windowId, action);
                }
                return;
            }
        } else if (button.id != 1) return;
        mc.thePlayer.closeScreen();
    }

    @Override
    protected void keyTyped(char character, int code) {
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            actionPerformed(save);
        } else if (address.textboxKeyTyped(character, code)) {
            edited = true;
        } else {
            super.keyTyped(character, code);
        }
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        address.mouseClicked(x, y, button);
        super.mouseClicked(x, y, button);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        save.enabled = waiting == 0 && retry == 0 && parse() != 0;
        super.drawScreen(mouseX, mouseY, partialTicks);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_BLEND);
        address.setTextColor(parse() != 0 ? 0xD4F1F1 : 0xFF9984);
        address.drawTextBox();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, 0xFF5F7179);
        drawRect(guiLeft + 1, guiTop + 1, guiLeft + xSize - 1, guiTop + ySize - 1, 0xFF1F282E);
        drawRect(guiLeft + 1, guiTop + 1, guiLeft + xSize - 1, guiTop + 20, 0xFF35464E);
        drawRect(guiLeft + 12, guiTop + 50, guiLeft + xSize - 12, guiTop + 52, 0xFF0D1316);
        int capacity = container.capacity();
        if (capacity > 0) {
            int width = (int) ((long) (xSize - 24) * Math.min(capacity, container.energy()) / capacity);
            drawRect(guiLeft + 12, guiTop + 50, guiLeft + 12 + width, guiTop + 52, 0xFF75D9CB);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRendererObj.drawString(I18n.format(LANG + "title"), 12, 6, 0xF5F9FA);
        int status = container.status();
        String key = switch (status) {
            case GatewayContainer.READY -> "online";
            case GatewayContainer.NO_POWER -> "power";
            case GatewayContainer.UNAVAILABLE -> "unavailable";
            default -> "disabled";
        };
        fontRendererObj
            .drawString(I18n.format(LANG + key), 12, 26, status == GatewayContainer.READY ? 0x75D9CB : 0xFFBD79);
        fontRendererObj
            .drawString(I18n.format(LANG + "energy", container.energy(), container.capacity()), 12, 38, 0xA8BDC6);
        fontRendererObj.drawString(I18n.format(LANG + "lan"), 12, 59, 0xE2EEF1);
        String hint = save.enabled ? "hint" : "invalid";
        if (waiting > 0) hint = "saving";
        else if (retry > 0) hint = "retry";
        fontRendererObj.drawString(I18n.format(LANG + hint), 12, 96, save.enabled || waiting > 0 ? 0xA8BDC6 : 0xFF9984);
    }
}
