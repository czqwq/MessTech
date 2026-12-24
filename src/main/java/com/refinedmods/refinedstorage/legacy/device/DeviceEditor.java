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

    private static final int[] PRIORITY_STEPS = { -10, -5, -1, 0, 1, 5, 10 };
    private static final int[] AMOUNT_STEPS = { -64, -10, -1, 0, 1, 10, 64 };
    private final DeviceContainer menu;
    private final FontRenderer font;
    private final int index;
    private final int slot;
    private final DeviceOption option;
    private final int direction;
    private final int version;
    private final RSKey filter;
    private final String title;
    private final long min;
    private final long max;
    private final GuiButton[] changes = new GuiButton[7];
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
        DeviceOption button = index < 0 ? null : menu.options.get(index);
        direction = button == DeviceOption.PRIORITIES ? DeviceScreen.priorityMode() : 0;
        option = button == null ? null : button.priorityMode(direction);
        version = menu.settingsVersion;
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
            input = new GuiTextField(font, x + 10, y + 19, 152, 17);
            input.setMaxStringLength(option == DeviceOption.NAME ? 32 : 20);
            input.setText(value);
            input.setFocused(true);
            input.setCanLoseFocus(false);
            input.setSelectionPos(0);
            if (option != DeviceOption.NAME) {
                int[] increments = filter == null ? PRIORITY_STEPS : AMOUNT_STEPS;
                for (int i = 0; i < increments.length; i++) {
                    int amount = increments[i];
                    String label = amount == 0 ? Long.toString(reset()) : (amount > 0 ? "+" : "") + amount;
                    changes[i] = new GuiButton(amount, x + 10 + i * 22, y + 39, 20, 20, label);
                }
            }
        }
        confirm = new GuiButton(1, x + 9, y + 62, 74, 20, StatCollector.translateToLocal("gui.done"));
        cancel = new GuiButton(2, x + 89, y + 62, 74, 20, StatCollector.translateToLocal("gui.cancel"));
    }

    private String initialValue() {
        if (filter != null) return Long.toString(menu.node.amounts[slot]);
        if (option == DeviceOption.NAME) return menu.node.config.getString("name");
        return Integer.toString(option.value(menu.node));
    }

    private long reset() {
        return filter == null ? 0 : min;
    }

    private boolean stale() {
        return version != menu.settingsVersion || !menu.editable
            || (filter != null && (!menu.numbered() || !filter.equals(menu.node.filters[slot])));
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
        if (stale()) return false;
        if (option == DeviceOption.VOID) return option.value(menu.node) == 0 && option.enabled(menu.node);
        if (option == DeviceOption.NAME) return true;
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
        font.drawString(font.trimStringToWidth(title, 152), x + 10, y + 7, 0x303030);
        confirm.enabled = valid();
        if (stale()) {
            font.drawSplitString(tr("changed"), x + 10, y + 24, 152, 0x90231B);
        } else if (input == null) {
            font.drawSplitString(tr("void.confirm"), x + 10, y + 24, 152, 0x90231B);
        } else {
            input.setTextColor(confirm.enabled ? 0xE0E0E0 : 0xFF8080);
            input.drawTextBox();
            if (option == DeviceOption.NAME) {
                font.drawString(font.trimStringToWidth(tr("name.help"), 152), x + 10, y + 47, 0x454545);
            } else {
                for (GuiButton change : changes) {
                    change.enabled = change.id == 0 || confirm.enabled;
                    change.drawButton(mc, mouseX, mouseY);
                }
            }
        }
        confirm.drawButton(mc, mouseX, mouseY);
        cancel.drawButton(mc, mouseX, mouseY);
        GL11.glPopAttrib();
    }

    String hint(int mouseX, int mouseY) {
        if (stale() || changes[0] == null) return null;
        if (DeviceScreen.hit(mouseX, mouseY, x + 76, y + 39, 20, 20)) return tr("reset", reset());
        if (DeviceScreen.hit(mouseX, mouseY, x + 10, y + 19, 152, 17)) return tr(valid() ? "wheel" : "invalid");
        return null;
    }

    boolean click(Minecraft mc, int mouseX, int mouseY, int button) {
        if (button == 0) {
            if (confirm.mousePressed(mc, mouseX, mouseY)) return apply();
            if (cancel.mousePressed(mc, mouseX, mouseY)) return true;
            if (!stale() && changes[0] != null) {
                for (GuiButton change : changes) {
                    if (!change.mousePressed(mc, mouseX, mouseY)) continue;
                    if (change.id == 0) input.setText(Long.toString(reset()));
                    else adjust(change.id);
                    return false;
                }
            }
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
        if (stale() || changes[0] == null) return;
        adjust(stepSize(direction));
    }

    private void adjust(int amount) {
        Long value = parsed();
        if (value != null) input.setText(Long.toString(DeviceOption.adjust(value, amount, min, max)));
    }

    static int stepSize(int direction) {
        return direction * (GuiScreen.isCtrlKeyDown() ? 100 : GuiScreen.isShiftKeyDown() ? 10 : 1);
    }

    private boolean apply() {
        if (!valid()) return false;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("version", version);
        if (filter != null) {
            payload.setInteger("slot", slot);
            payload.setLong("amount", parsed());
            menu.send("amount", payload);
        } else {
            payload.setInteger("index", index);
            payload.setInteger("direction", direction);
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
