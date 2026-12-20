package com.refinedmods.refinedstorage.legacy.automation;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The original amount_with_inventory layout, with absolute mB in place of fractional buckets. */
@SideOnly(Side.CLIENT)
public final class RegulatorScreen extends GuiContainer {

    private static final ResourceLocation BACKGROUND = new ResourceLocation(
        "refinedstorage",
        "textures/gui/automation/amount_with_inventory.png");
    private static final int[] STEPS = { 1, 10, 64, -1, -10, -64 };
    private final RegulatorContainer menu;
    private GuiTextField amount;

    public RegulatorScreen(RegulatorContainer menu) {
        super(menu);
        this.menu = menu;
        xSize = 176;
        ySize = 188;
    }

    @Override
    public void initGui() {
        super.initGui();
        String previous = amount == null ? Long.toString(menu.amount()) : amount.getText();
        amount = new GuiTextField(fontRendererObj, guiLeft + 45, guiTop + 51, 59, 10);
        amount.setEnableBackgroundDrawing(false);
        amount.setMaxStringLength(19);
        amount.setText(previous);
        Keyboard.enableRepeatEvents(true);
        for (int i = 0; i < STEPS.length; i++) {
            int value = STEPS[i];
            buttonList.add(
                new GuiButton(
                    i,
                    guiLeft + 40 + i % 3 * 32,
                    guiTop + (i < 3 ? 20 : 70),
                    30,
                    20,
                    (value > 0 ? "+" : "") + value));
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        amount.updateCursorCounter();
    }

    private long target() {
        try {
            return Math.max(0, Long.parseLong(amount.getText()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void update(String action, RSKey ghost) {
        long value = target();
        if (value <= 0) return;
        NBTTagCompound message = new NBTTagCompound();
        message.setLong("amount", value);
        if (ghost != null) message.setTag("key", ghost.write());
        menu.send(action, message);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id < 0 || button.id >= STEPS.length) return;
        long value = target();
        int step = STEPS[button.id];
        long next = step > 0 && value > Long.MAX_VALUE - step ? Long.MAX_VALUE : Math.max(1, value + step);
        amount.setText(Long.toString(next));
        update("amount", null);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (amount.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                amount.setFocused(false);
                if (target() == 0) amount.setText(Long.toString(menu.amount()));
                return;
            }
            if (keyCode != Keyboard.KEY_ESCAPE) {
                String old = amount.getText();
                if (amount.textboxKeyTyped(typedChar, keyCode) && !old.equals(amount.getText())) {
                    if (!amount.getText()
                        .isEmpty()
                        && !amount.getText()
                            .chars()
                            .allMatch(c -> c >= '0' && c <= '9')) {
                        amount.setText(old);
                    } else update("amount", null);
                }
                return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    private boolean overFilter(int x, int y) {
        return x >= guiLeft + 115 && y >= guiTop + 46 && x < guiLeft + 133 && y < guiTop + 64;
    }

    public RSKey keyAt(int x, int y) {
        return overFilter(x, y) ? menu.key() : null;
    }

    public boolean drop(int x, int y, RSKey key, long count) {
        if (!overFilter(x, y) || key == null) return false;
        if (target() <= 1 && count > 0) amount.setText(Long.toString(count));
        update("drag", key);
        return true;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        amount.mouseClicked(x, y, button);
        if (!amount.isFocused() && target() == 0) amount.setText(Long.toString(menu.amount()));
        if (overFilter(x, y)) {
            ItemStack cursor = mc.thePlayer.inventory.getItemStack();
            if (cursor != null && (button == 0 || button == 1)) {
                update(button == 1 || isShiftKeyDown() ? "fluid" : "item", null);
            } else if (cursor == null && (button == 0 || button == 1)) {
                menu.send("clear");
                amount.setText("1");
            }
            return;
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(BACKGROUND);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);
        amount.setTextColor(target() > 0 ? 0xFFFFFF : 0xFF6060);
        amount.drawTextBox();
        RSKey key = menu.key();
        if (key != null) drawResource(key);
        if (overFilter(x, y)) drawRect(guiLeft + 116, guiTop + 47, guiLeft + 132, guiTop + 63, 0x66FFFFFF);
    }

    private void drawResource(RSKey key) {
        int x = guiLeft + 116;
        int y = guiTop + 47;
        if (key.isFluid()) {
            FluidStack fluid = key.fluid(1000);
            if (fluid == null) return;
            IIcon icon = fluid.getFluid()
                .getIcon(fluid);
            if (icon == null) return;
            int color = fluid.getFluid()
                .getColor(fluid);
            mc.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            GL11.glColor4f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
            drawTexturedModelRectFromIcon(x, y, icon, 16, 16);
            GL11.glColor4f(1, 1, 1, 1);
        } else {
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), key.item(1), x, y);
            RenderHelper.disableStandardItemLighting();
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRendererObj
            .drawString(StatCollector.translateToLocal("item.refinedstorage.regulator_upgrade.name"), 8, 6, 0x404040);
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"), 8, 94, 0x404040);
        RSKey key = menu.key();
        if (key != null && key.isFluid()) fontRendererObj.drawString("mB", 24, 51, 0x404040);
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        super.drawScreen(x, y, ticks);
        if (!overFilter(x, y) || mc.thePlayer.inventory.getItemStack() != null) return;
        List<String> lines = new ArrayList<>();
        RSKey key = menu.key();
        if (key != null) lines.add(key.name());
        lines.add(StatCollector.translateToLocal("refinedstorage.regulator.select"));
        lines.add(StatCollector.translateToLocal("refinedstorage.regulator.remove"));
        drawHoveringText(lines, x, y, fontRendererObj);
    }
}
