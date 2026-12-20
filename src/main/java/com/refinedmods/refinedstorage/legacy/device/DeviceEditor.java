package com.refinedmods.refinedstorage.legacy.device;

import static com.refinedmods.refinedstorage.legacy.device.DeviceText.tr;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Amount, priority and name edits stay in the current window to retain the server's interaction checks. */
@SideOnly(Side.CLIENT)
final class DeviceEditor extends Gui {

    private final DeviceContainer menu;
    private final FontRenderer font;
    private final int index;
    private final int slot;
    private final DeviceOption option;
    private final RSKey filter;
    private final String title;
    private final long min;
    private final long max;
    private GuiTextField input;
    private GuiButton confirm;
    private GuiButton cancel;
    private int x;
    private int y;

    DeviceEditor(DeviceContainer menu, FontRenderer font, int index, int slot) {
        this.menu = menu;
        this.font = font;
        this.index = index;
        this.slot = slot;
        this.option = index < 0 ? null : menu.options.get(index);
        this.filter = slot < 0 ? null : menu.node.filters[slot];
        title = filter == null ? tr(option.label) : tr(filter.isFluid() ? "amount.fluidTitle" : "amount.title");
        min = filter == null ? Integer.MIN_VALUE : menu.minAmount();
        max = filter == null ? Integer.MAX_VALUE : menu.maxAmount(filter);
    }

    void position(int width, int height) {
        x = (width - 172) / 2;
        y = (height - 92) / 2;
        if (option != DeviceOption.VOID) {
            String value = input == null ? initialValue() : input.getText();
            input = new GuiTextField(font, x + 10, y + 23, 152, 17);
            input.setMaxStringLength(option == DeviceOption.NAME ? 32 : 20);
            input.setText(value);
            input.setFocused(true);
            input.setCanLoseFocus(false);
            input.setSelectionPos(0);
        }
        confirm = new GuiButton(1, x + 9, y + 62, 74, 20, StatCollector.translateToLocal("gui.done"));
        cancel = new GuiButton(2, x + 89, y + 62, 74, 20, StatCollector.translateToLocal("gui.cancel"));
    }

    private String initialValue() {
        if (filter != null) return Long.toString(menu.node.amounts[slot]);
        if (option == DeviceOption.NAME) return menu.node.config.getString("name");
        return Integer.toString(option.value(menu.node));
    }

    void tick() {
        if (input != null) input.updateCursorCounter();
    }

    private Long parsed() {
        try {
            return Long.parseLong(
                input.getText()
                    .trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private boolean valid() {
        if (!menu.editable) return false;
        if (option == DeviceOption.VOID) return option.value(menu.node) == 0 && option.enabled(menu.node);
        if (option == DeviceOption.NAME) return true;
        if (filter != null && !filter.equals(menu.node.filters[slot])) return false;
        Long value = parsed();
        return value != null && value >= min && value <= max;
    }

    void draw(Minecraft mc, int width, int height, int mouseX, int mouseY) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        drawRect(0, 0, width, height, 0x98000000);
        mc.getTextureManager()
            .bindTexture(DeviceScreen.CONTROLS);
        GL11.glColor4f(1, 1, 1, 1);
        drawTexturedModalRect(x, y, 0, 145, 172, 92);
        font.drawString(title, x + 10, y + 9, 0x303030);
        confirm.enabled = valid();
        if (input == null) {
            font.drawSplitString(tr("void.confirm"), x + 10, y + 24, 152, 0x90231B);
        } else {
            input.setTextColor(confirm.enabled ? 0xE0E0E0 : 0xFF8080);
            input.drawTextBox();
            String hint = option == DeviceOption.NAME ? tr("name.help") : tr("wheel");
            if (!confirm.enabled) hint = tr("invalid");
            font.drawString(font.trimStringToWidth(hint, 152), x + 10, y + 47, confirm.enabled ? 0x454545 : 0x90231B);
        }
        confirm.drawButton(mc, mouseX, mouseY);
        cancel.drawButton(mc, mouseX, mouseY);
        GL11.glPopAttrib();
    }

    boolean click(Minecraft mc, int mouseX, int mouseY, int button) {
        if (button == 0) {
            if (confirm.mousePressed(mc, mouseX, mouseY)) return apply();
            if (cancel.mousePressed(mc, mouseX, mouseY)) return true;
        }
        if (input != null) input.mouseClicked(mouseX, mouseY, button);
        return false;
    }

    boolean key(char character, int code) {
        if (code == Keyboard.KEY_ESCAPE) return true;
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) return apply();
        if (input != null) input.textboxKeyTyped(character, code);
        return false;
    }

    void step(int direction) {
        if (input == null || option == DeviceOption.NAME) return;
        Long value = parsed();
        if (value != null) input.setText(Long.toString(adjust(value, direction, min, max)));
    }

    static long adjust(long value, int direction, long min, long max) {
        long by = GuiScreen.isCtrlKeyDown() ? 100 : GuiScreen.isShiftKeyDown() ? 10 : 1;
        value = Math.max(min, Math.min(max, value));
        if (direction > 0) return value > max - by ? max : value + by;
        return value < min + by ? min : value - by;
    }

    private boolean apply() {
        if (!valid()) return false;
        NBTTagCompound payload = new NBTTagCompound();
        if (filter != null) {
            payload.setInteger("slot", slot);
            payload.setLong("amount", parsed());
            menu.send("amount", payload);
        } else {
            payload.setInteger("index", index);
            if (option == DeviceOption.NAME) payload.setString(
                "name",
                input.getText()
                    .trim());
            else if (option == DeviceOption.VOID) payload.setBoolean("confirm", true);
            else payload.setInteger("priority", parsed().intValue());
            menu.send("option", payload);
        }
        return true;
    }
}
