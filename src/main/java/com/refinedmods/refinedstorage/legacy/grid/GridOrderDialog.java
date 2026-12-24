package com.refinedmods.refinedstorage.legacy.grid;

import static com.refinedmods.refinedstorage.legacy.grid.GridScreen.exact;
import static com.refinedmods.refinedstorage.legacy.grid.GridScreen.inside;
import static com.refinedmods.refinedstorage.legacy.grid.GridScreen.text;

import java.util.Locale;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.lwjgl.input.Keyboard;

import com.refinedmods.refinedstorage.legacy.RSKey;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The preview does not reserve anything. Starting uses the specific preview ticket once. */
@SideOnly(Side.CLIENT)
final class GridOrderDialog extends Gui {

    private static final int WIDTH = 252;
    private static final int HEIGHT = 172;
    private static final int[] STEPS = { -64, -10, -1, 1, 10, 64 };
    private final GridScreen screen;
    private final GridContainer menu;
    private final FontRenderer font;
    private final GridCatalog.Entry target;
    private final GuiTextField count;
    private final GridPreferences prefs = GridPreferences.get();
    private NBTTagCompound preview;
    private boolean waiting;
    private boolean findingMaximum;
    private int sequence;
    private String error;
    private int requested;
    private int timeout;

    GridOrderDialog(GridScreen screen, GridContainer menu, FontRenderer font, GridCatalog.Entry entry) {
        this.screen = screen;
        this.menu = menu;
        this.font = font;
        target = entry;
        menu.order = null;
        count = new GuiTextField(font, 58, 60, WIDTH - 116, 18);
        count.setMaxStringLength(10);
        count.setCanLoseFocus(false);
        count.setFocused(true);
        initialAmount(
            GridAmounts.initial(
                entry.key()
                    .isFluid()));
    }

    void initialAmount(int amount) {
        count.setText(Integer.toString(Math.max(1, amount)));
        count.setSelectionPos(0);
    }

    private int left() {
        return (screen.width - WIDTH) / 2;
    }

    private int top() {
        return (screen.height - HEIGHT) / 2;
    }

    void tick() {
        count.updateCursorCounter();
        if (waiting && --timeout <= 0) {
            waiting = false;
            error = "unavailable";
            preview = null;
        }
        NBTTagCompound packet = menu.order;
        menu.order = null;
        if (packet == null || !waiting || packet.getInteger("seq") != sequence) return;
        if (packet.hasKey("max") && findingMaximum) {
            waiting = false;
            findingMaximum = false;
            int available = packet.getInteger("max");
            if (available > 0) initialAmount(available);
            else error = "plan.missing_resources";
            return;
        }
        if (packet.hasKey("result")) {
            waiting = false;
            findingMaximum = false;
            String result = packet.getString("result");
            if ("started".equals(result)) {
                screen.craftingStarted(target.key());
                screen.showNotice("started");
                screen.closeOrder();
            } else {
                preview = null;
                error = result;
            }
        } else if (packet.getInteger("id") == target.id() && packet.getInteger("count") == requested
            && (preview == null || preview.getInteger("ticket") == packet.getInteger("ticket"))) {
                preview = packet;
                waiting = false;
            }
    }

    private void request(String action, NBTTagCompound data) {
        if ("preview".equals(action)) sequence = ++menu.catalog.orderSequence;
        data.setInteger("seq", sequence);
        findingMaximum = data.getBoolean("max");
        waiting = true;
        timeout = 200;
        error = null;
        menu.send(action, data);
    }

    private boolean success() {
        return preview != null && "SUCCESS".equals(preview.getString("type"));
    }

    private void maximum() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("id", target.id());
        data.setBoolean("max", true);
        request("preview", data);
    }

    private void submit() {
        if (waiting) return;
        NBTTagCompound data = new NBTTagCompound();
        if (preview == null) {
            requested = GridAmounts.parse(count.getText());
            if (requested <= 0) {
                error = "invalid_amount";
                return;
            }
            data.setInteger("id", target.id());
            data.setInteger("count", requested);
            data.setBoolean("tree", prefs.treePreview());
            request("preview", data);
        } else if (success()) {
            data.setInteger("ticket", preview.getInteger("ticket"));
            data.setBoolean("notify", prefs.notifyOnCompletion());
            request("start", data);
        }
    }

    private void page(int direction) {
        if (waiting || preview == null) return;
        int next = preview.getInteger("page") + direction;
        if (next < 0 || next >= preview.getInteger("pages")) return;
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("ticket", preview.getInteger("ticket"));
        data.setInteger("page", next);
        request("page", data);
    }

    private void adjust(int step) {
        int value = GridAmounts.adjusted(GridAmounts.parse(count.getText()), step);
        count.setText(Integer.toString(value));
        error = null;
    }

    private void back() {
        if (findingMaximum) {
            NBTTagCompound data = new NBTTagCompound();
            data.setInteger("seq", sequence);
            data.setBoolean("cancel", true);
            menu.send("preview", data);
        }
        if (preview == null || waiting) screen.closeOrder();
        else preview = null;
    }

    void wheel(int direction) {
        if (waiting) return;
        if (preview != null) page(-direction);
        else adjust(direction);
    }

    void key(char typed, int code) {
        if (code == Keyboard.KEY_ESCAPE) back();
        else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) submit();
        else if (code == Keyboard.KEY_LEFT && preview != null) page(-1);
        else if (code == Keyboard.KEY_RIGHT && preview != null) page(1);
        else if (!waiting && preview == null && (typed < ' ' || typed >= '0' && typed <= '9')) {
            count.textboxKeyTyped(typed, code);
            error = null;
        }
    }

    void click(int mouseX, int mouseY, int button) {
        int x = mouseX - left();
        int y = mouseY - top();
        if (button != 0) return;
        if (inside(x, y, 7, 147, 70, 18)) back();
        else if (inside(x, y, 175, 147, 70, 18)) submit();
        else if (!waiting && preview == null) {
            if (inside(x, y, 11, 60, 42, 18)) {
                prefs.toggleTreePreview();
                return;
            }
            if (inside(x, y, 199, 60, 42, 18)) {
                maximum();
                return;
            }
            if (inside(x, y, 51, 112, 150, 18)) {
                prefs.toggleNotification();
                return;
            }
            count.mouseClicked(mouseX, mouseY, button);
            for (int i = 0; i < STEPS.length; i++) {
                if (inside(x, y, 12 + i * 38, 89, 36, 18)) adjust(STEPS[i]);
            }
        } else if (inside(x, y, 82, 147, 18, 18)) page(-1);
        else if (inside(x, y, 152, 147, 18, 18)) page(1);
    }

    private void button(String label, int x, int y, int width, boolean enabled, int mouseX, int mouseY) {
        int color = !enabled ? 0xff494949 : inside(mouseX, mouseY, x, y, width, 18) ? 0xff748cba : 0xff686868;
        drawRect(x, y, x + width, y + 18, 0xff171717);
        drawRect(x + 1, y + 1, x + width - 1, y + 17, color);
        drawCenteredString(font, label, x + width / 2, y + 5, enabled ? 0xffffff : 0x888888);
    }

    void draw(int mouseX, int mouseY) {
        int x = left();
        int y = top();
        drawRect(x, y, x + WIDTH, y + HEIGHT, 0xff13181d);
        drawRect(x + 1, y + 1, x + WIDTH - 1, y + HEIGHT - 1, 0xffbfbfbf);
        drawRect(x + 3, y + 3, x + WIDTH - 3, y + HEIGHT - 3, 0xff303641);
        screen.icon(target.key(), x + 7, y + 7);
        String quantity = preview != null ? exact(
            requested,
            target.key()
                .isFluid())
            : "";
        int right = x + WIDTH - 8 - font.getStringWidth(quantity);
        font.drawString(quantity, right, y + 11, 0xa2e9fc);
        font.drawString(
            font.trimStringToWidth(
                target.key()
                    .name(),
                right - x - 31),
            x + 27,
            y + 11,
            0xffffff);
        if (preview == null) {
            drawCenteredString(
                font,
                text(
                    target.key()
                        .isFluid() ? "amount_fluid" : "amount"),
                x + WIDTH / 2,
                y + 41,
                0xffffff);
            count.xPosition = x + 58;
            count.yPosition = y + 60;
            count.drawTextBox();
            button(text(prefs.treePreview() ? "tree" : "list"), x + 11, y + 60, 42, !waiting, mouseX, mouseY);
            button(text("max"), x + 199, y + 60, 42, !waiting, mouseX, mouseY);
            button(
                text(prefs.notifyOnCompletion() ? "notify.on" : "notify.off"),
                x + 51,
                y + 112,
                150,
                !waiting,
                mouseX,
                mouseY);
            for (int i = 0; i < STEPS.length; i++) {
                int step = STEPS[i];
                button((step > 0 ? "+" : "") + step, x + 12 + i * 38, y + 89, 36, !waiting, mouseX, mouseY);
            }
            if (error != null) drawCenteredString(font, text(error), x + WIDTH / 2, y + 134, 0xff9999);
        } else drawPreview(x, y, mouseX, mouseY);
        if (waiting) drawCenteredString(font, text("loading"), x + WIDTH / 2, y + 152, 0xffffff);
        button(text(preview == null || waiting ? "cancel" : "back"), x + 7, y + 147, 70, true, mouseX, mouseY);
        button(
            text(preview == null ? "preview" : "start"),
            x + 175,
            y + 147,
            70,
            !waiting && (preview == null || success()),
            mouseX,
            mouseY);
    }

    private void drawPreview(int x, int y, int mouseX, int mouseY) {
        String kind = preview.getString("type")
            .toLowerCase(Locale.ROOT);
        drawCenteredString(font, text("plan." + kind), x + WIDTH / 2, y + 26, success() ? 0x99ffbb : 0xff9999);
        NBTTagList items = preview.getTagList("items", NBT.TAG_COMPOUND);
        for (int i = 0; i < items.tagCount(); ++i) {
            NBTTagCompound row = items.getCompoundTagAt(i);
            RSKey key = RSKey.read(row.getCompoundTag("key"));
            int top = y + 39 + i * 26;
            drawRect(x + 6, top, x + WIDTH - 6, top + 24, 0xff222832);
            int indent = Math.min(row.getInteger("depth"), 8) * 5;
            if (indent > 0) {
                drawRect(x + 7, top + 11, x + 7 + indent, top + 12, 0xff7d93ac);
                drawRect(x + 7, top, x + 8, top + 11, 0xff7d93ac);
            }
            if (key != null) screen.icon(key, x + 9 + indent, top + 4);
            String name = key == null ? row.getString("name") : key.name();
            if (preview.getBoolean("tree")) {
                int parent = row.getInteger("parent");
                name = (parent > 0 ? "#" + parent + " > " : "") + "#" + row.getInteger("index") + " " + name;
            }
            font.drawString(font.trimStringToWidth(name, WIDTH - 39 - indent), x + 30 + indent, top + 2, 0xffffff);
            boolean fluid = row.getBoolean("fluid");
            String values = text(
                "plan.row",
                exact(row.getLong("available"), fluid),
                exact(row.getLong("craft"), fluid),
                exact(row.getLong("missing"), fluid));
            int width = Math.max(1, font.getStringWidth(values));
            float scale = Math.min(1f, (WIDTH - 39f - indent) / width);
            org.lwjgl.opengl.GL11.glPushMatrix();
            org.lwjgl.opengl.GL11.glTranslatef(x + 30 + indent, top + 13, 0);
            org.lwjgl.opengl.GL11.glScalef(scale, scale, 1);
            font.drawString(values, 0, 0, row.getLong("missing") > 0 ? 0xff9999 : 0xa2e9fc);
            org.lwjgl.opengl.GL11.glPopMatrix();
        }
        if (waiting) return;
        int page = preview.getInteger("page");
        int pages = preview.getInteger("pages");
        button("<", x + 82, y + 147, 18, page > 0, mouseX, mouseY);
        drawCenteredString(font, (page + 1) + "/" + pages, x + WIDTH / 2, y + 152, 0xffffff);
        button(">", x + 152, y + 147, 18, page + 1 < pages, mouseX, mouseY);
    }
}
