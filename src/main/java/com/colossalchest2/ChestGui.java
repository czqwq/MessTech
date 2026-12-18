package com.colossalchest2;

import static com.colossalchest2.ChestContainer.*;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.colossalchest2.ColossalChests.Upgrade;
import com.colossalchest2.inventory.ChestSearch;
import com.colossalchest2.storage.CompressionFamily;
import com.colossalchest2.storage.DeepSlot;

public final class ChestGui extends GuiContainer {

    private final ChestView view;
    private GuiTextField search;
    private int page;
    private int upgradePage;

    private int visibleUpgrades() {
        upgradePage = Math.min(upgradePage, Math.max(0, (view.sockets - 1) / 7));
        return Math.min(7, view.sockets - upgradePage * 7);
    }

    private int matches;
    private final int[] filtered = new int[108];
    private final Set<Integer> drag = new LinkedHashSet<>();
    private boolean customClick;
    private boolean oneEach;
    private final int[] preview = new int[108];

    public ChestGui(ChestContainer menu) {
        super(menu);
        this.view = menu.snapshot;
        xSize = 176;
        ySize = 218;
    }

    public static String compact(long value) {
        if (value < 1000) return Long.toString(value);
        int unit = 0;
        double n = value;
        while (n >= 1000 && unit < 6) {
            n /= 1000;
            unit++;
        }
        return (n < 10 ? String.format(java.util.Locale.ROOT, "%.1f", Math.floor(n * 10) / 10)
            : Integer.toString((int) n)) + " kMGTPE".charAt(unit);
    }

    private String tr(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("gui.colossalchests2." + key, args);
    }

    @Override
    public void initGui() {
        super.initGui();
        String query = search == null ? "" : search.getText();
        search = new GuiTextField(fontRendererObj, guiLeft + 9, guiTop + 7, 158, 12);
        search.setMaxStringLength(64);
        search.setText(query);
    }

    private int pages() {
        return Math.max(1, (matches + 35) / 36);
    }

    private void filter() {
        matches = 0;
        for (int i = 0; i < view.size; i++) {
            if (search.getText()
                .isEmpty()
                || ChestSearch.matches(
                    view.slots[i],
                    search.getText(),
                    ItemStack::getDisplayName,
                    s -> s.getTooltip(mc.thePlayer, false)))
                filtered[matches++] = i;
        }
        page = Math.max(0, Math.min(page, pages() - 1));
    }

    private int index(int x, int y) {
        int dx = x - guiLeft - 7, dy = y - guiTop - 41;
        if (dx < 0 || dy < 0 || dx >= 162 || dy >= 72) return -1;
        int n = page * 36 + dy / 18 * 9 + dx / 18;
        return n < matches ? filtered[n] : -1;
    }

    private void well(int x, int y, int color) {
        drawRect(x - 1, y - 1, x + 17, y + 17, 0xffeeeeee);
        drawRect(x - 1, y - 1, x + 16, y + 16, 0xff454545);
        drawRect(x, y, x + 16, y + 16, color);
    }

    private void item(ItemStack stack, int x, int y) {
        if (stack == null) return;
        GL11.glColor4f(1, 1, 1, 1);
        RenderHelper.enableGUIStandardItemLighting();
        itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x, y);
        RenderHelper.disableStandardItemLighting();
    }

    private ItemStack shown(DeepSlot slot) {
        return view.has(Upgrade.COMPRESSION) ? slot.getCompressionForm()
            .orElse(slot.getPrototype()) : slot.getPrototype();
    }

    private long amount(DeepSlot slot) {
        if (view.has(Upgrade.COMPRESSION)) {
            CompressionFamily family = slot.family()
                .orElse(null);
            if (family != null && family.indexOf(shown(slot)) >= 0) return family.fromBaseUnits(
                family.indexOf(shown(slot)),
                family.toBaseUnits(0, slot.getCount()) + slot.getRemainder());
        }
        return slot.getCount();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int mouseX, int mouseY) {
        filter();
        ItemStack cursor = mc.thePlayer.inventory.getItemStack();
        java.util.Arrays.fill(preview, 0);
        if (cursor != null && drag.size() > 1) spread(
            drag,
            cursor.stackSize,
            oneEach,
            (i, n) -> preview[i] = i < view.size ? Math.min(n, view.room[i]) : 0);
        GL11.glColor4f(1, 1, 1, 1);
        drawRect(guiLeft, guiTop, guiLeft + xSize, guiTop + ySize, 0xff373737);
        drawRect(guiLeft + 1, guiTop + 1, guiLeft + xSize - 2, guiTop + ySize - 2, 0xffdddddd);
        drawRect(guiLeft + 3, guiTop + 3, guiLeft + xSize - 3, guiTop + ySize - 3, 0xffc6c6c6);
        for (Slot slot : inventorySlots.inventorySlots)
            well(guiLeft + slot.xDisplayPosition, guiTop + slot.yDisplayPosition, 0xff8b8b8b);
        // These icons are drawn before GuiContainer sets the inventory light map.
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
        for (int i = 0; i < visibleUpgrades(); i++) {
            well(guiLeft + 8 + i * 18, guiTop + 23, 0xff567488);
            item(view.upgrades[upgradePage * 7 + i], guiLeft + 8 + i * 18, guiTop + 23);
        }
        if (view.sockets > 7) fontRendererObj.drawString(">", guiLeft + 138, guiTop + 27, 0x404040);
        search.drawTextBox();
        if (!search.isFocused() && search.getText()
            .isEmpty()) fontRendererObj.drawString(tr("find"), guiLeft + 13, guiTop + 9, 0x999999);
        for (int n = 0; n < 36 && page * 36 + n < matches; n++) {
            int id = filtered[page * 36 + n];
            DeepSlot slot = view.slots[id];
            int x = guiLeft + 8 + n % 9 * 18, y = guiTop + 42 + n / 9 * 18;
            well(x, y, slot.isLocked() ? 0xff947435 : 0xff878787);
            if (!slot.isEmpty()) {
                item(shown(slot), x, y);
                GL11.glPushMatrix();
                GL11.glTranslated(x + 16, y + 11, 160);
                GL11.glScalef(.5f, .5f, 1);
                String count = compact(amount(slot)) + (slot.getRemainder() > 0 ? "+" : "");
                fontRendererObj.drawStringWithShadow(count, -fontRendererObj.getStringWidth(count), 0, 0xffffff);
                GL11.glPopMatrix();
                if (slot.isLocked()) drawRect(x, y, x + 4, y + 4, 0xffffc72c);
                if (slot.isVoiding()) drawRect(x + 12, y, x + 16, y + 4, 0xffcb4763);
            }
            if (preview[id] > 0) {
                if (slot.isEmpty()) item(cursor, x, y);
                GL11.glPushMatrix();
                GL11.glTranslated(x, y, 170);
                GL11.glScalef(.65f, .65f, 1);
                fontRendererObj.drawStringWithShadow("+" + preview[id], 0, 0, 0x80ff80);
                GL11.glPopMatrix();
            }
            if (drag.contains(id) || index(mouseX, mouseY) == id) drawRect(x, y, x + 16, y + 16, 0x66ffffff);
        }
        fontRendererObj.drawString("<", guiLeft + 8, guiTop + 119, 0x333333);
        fontRendererObj.drawString(">", guiLeft + 160, guiTop + 119, 0x333333);
        drawCenteredString(fontRendererObj, (page + 1) + " / " + pages(), guiLeft + 88, guiTop + 119, 0xffffff);
        if (view.has(Upgrade.LOCK)) fontRendererObj.drawString(tr("locks"), guiLeft + 25, guiTop + 119, 0x60400a);
        if (view.has(Upgrade.VOID)) fontRendererObj.drawString(tr("voids"), guiLeft + 117, guiTop + 119, 0x862538);
        fontRendererObj.drawString("?", guiLeft + 155, guiTop + 27, 0x404040);
        GL11.glColor4f(1, 1, 1, 1);
    }

    @Override
    public void drawScreen(int x, int y, float partial) {
        super.drawScreen(x, y, partial);
        if (mc.thePlayer.inventory.getItemStack() != null) return;
        int id = index(x, y);
        int dx = x - guiLeft, dy = y - guiTop;
        List<String> lines = new ArrayList<>();
        if (id >= 0 && !view.slots[id].isEmpty()) {
            DeepSlot slot = view.slots[id];
            lines.addAll(shown(slot).getTooltip(mc.thePlayer, false));
            long capacity = view.capacities[id];
            CompressionFamily familyView = slot.family()
                .orElse(null);
            if (familyView != null && familyView.indexOf(shown(slot)) >= 0) capacity = familyView
                .fromBaseUnits(familyView.indexOf(shown(slot)), familyView.toBaseUnits(0, capacity));
            lines.add(tr("stored", amount(slot), capacity));
            if (slot.isLocked()) lines.add(tr("locked_hint"));
            if (slot.isVoiding()) lines.add(tr("void_hint"));
            if (view.simplified[id]) lines.add(tr("simplified"));
            if (view.extractOnly[id]) lines.add(tr("extract_only"));
            if (view.has(Upgrade.COMPRESSION)) slot.family()
                .ifPresent(family -> {
                    long base = family.toBaseUnits(0, slot.getCount()) + slot.getRemainder();
                    for (int i = 0; i < family.size(); i++) lines.add(
                        family.get(i)
                            .getDisplayName() + " × "
                            + family.fromBaseUnits(i, base));
                    lines.add(tr("cycle"));
                });
        } else if (dy >= 22 && dy < 40 && dx >= 7 && dx < 7 + visibleUpgrades() * 18) {
            ItemStack upgrade = view.upgrades[upgradePage * 7 + (dx - 7) / 18];
            if (upgrade == null) lines.add(tr("socket"));
            else lines.addAll(upgrade.getTooltip(mc.thePlayer, false));
        } else if (dy >= 22 && dy < 40 && dx >= 133 && dx < 145 && view.sockets > 7) {
            lines.add(tr("socket") + " " + (upgradePage + 1) + " / " + ((view.sockets + 6) / 7));
        } else if (dy >= 22 && dy < 40 && dx >= 145 && dx < 168) {
            for (int i = 0; i < 4; i++) lines.add(tr("help" + i));
        } else if (dy >= 114 && dy < 133 && dx >= 22 && dx < 155) lines.add(tr("bulk"));
        if (!lines.isEmpty()) drawHoveringText(lines, x, y, fontRendererObj);
    }

    private void send(int slot, int action) {
        mc.playerController.windowClick(inventorySlots.windowId, slot, action, CUSTOM, mc.thePlayer);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        int dx = x - guiLeft, dy = y - guiTop;
        search.mouseClicked(x, y, button);
        customClick = true;
        if (search.isFocused()) {
            if (button == 1) search.setText("");
            return;
        }
        if (dy >= 22 && dy < 40 && dx >= 7 && dx < 7 + visibleUpgrades() * 18) {
            send(upgradePage * 7 + (dx - 7) / 18, INSTALL);
            return;
        }
        if (dy >= 22 && dy < 40 && dx >= 133 && dx < 145 && view.sockets > 7) {
            upgradePage = Math.floorMod(upgradePage + (button == 1 ? -1 : 1), (view.sockets + 6) / 7);
            return;
        }
        if (dy >= 114 && dy < 133 && dx >= 7 && dx < 169) {
            if (dx < 22) page = Math.max(0, page - 1);
            else if (dx >= 155) page = Math.min(pages() - 1, page + 1);
            else if (dx < 66) send(0, button == 0 ? LOCK_ALL : UNLOCK);
            else if (dx > 110) send(0, button == 0 ? VOID_ALL : UNVOID);
            return;
        }
        int id = index(x, y);
        if (id < 0) {
            customClick = false;
            super.mouseClicked(x, y, button);
            return;
        }
        if (button == 2) send(id, FORM);
        else if (Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU))
            send(id, button == 0 ? LOCK : VOID);
        else if (isCtrlKeyDown()) send(id, ALL);
        else if (isShiftKeyDown()) send(id, MOVE);
        else if (mc.thePlayer.inventory.getItemStack() != null) {
            oneEach = button == 1;
            drag.add(id);
        } else send(id, button == 0 ? TAKE : HALF);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (!customClick) super.mouseClickMove(x, y, button, elapsed);
        else if (!drag.isEmpty() && index(x, y) >= 0) drag.add(index(x, y));
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (!customClick) {
            super.mouseMovedOrUp(x, y, button);
            return;
        }
        customClick = false;
        if (drag.size() == 1) send(
            drag.iterator()
                .next(),
            button == 0 ? TAKE : HALF);
        else if (!drag.isEmpty()) {
            send(0, START);
            for (int id : drag) send(id, ADD);
            send(0, button == 0 ? SPREAD : SINGLE);
        }
        drag.clear();
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || !drag.isEmpty()) return;
        int x = Mouse.getEventX() * width / mc.displayWidth;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        int slot = index(x, y);
        if (slot >= 0 && view.slots[slot].family()
            .isPresent() && !isShiftKeyDown()) send(slot, wheel > 0 ? PREVIOUS_FORM : FORM);
        else page = Math.max(0, Math.min(pages() - 1, page - Integer.signum(wheel)));
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (search.isFocused() && key != Keyboard.KEY_ESCAPE) {
            if (key == Keyboard.KEY_RETURN) search.setFocused(false);
            else if (search.textboxKeyTyped(c, key)) page = 0;
            return;
        }
        super.keyTyped(c, key);
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        search.updateCursorCounter();
    }
}
