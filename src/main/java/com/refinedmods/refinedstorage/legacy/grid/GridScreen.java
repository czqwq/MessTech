package com.refinedmods.refinedstorage.legacy.grid;

import static com.refinedmods.refinedstorage.legacy.grid.GridContainer.CELL;
import static com.refinedmods.refinedstorage.legacy.grid.GridContainer.COLUMNS;
import static com.refinedmods.refinedstorage.legacy.grid.GridContainer.GRID_START;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StatCollector;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.matrix.MatrixView;
import com.refinedmods.refinedstorage.legacy.wireless.RSWirelessKeys;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Virtual stock uses stable server ids. Only the player, disk and matrix have vanilla inventory slots. */
@SideOnly(Side.CLIENT)
public class GridScreen extends GuiContainer {

    private static final ResourceLocation CONTROLS = texture("controls");
    private static final int LEFT = 7;
    private static final int BAR = 174;
    private final GridContainer menu;
    private final GridCatalog catalog;
    private final GridPreferences prefs = GridPreferences.get();
    private final List<RSKey> sessionPins = new ArrayList<>();
    private final List<RSKey> pinned = new ArrayList<>();
    private RSKey draggedPin;
    private boolean fromPins;
    private int pinX;
    private int pinY;
    private final GridView view;
    private final ResourceLocation background;
    private final boolean nei = Loader.isModLoaded("NotEnoughItems");
    private final int bottom;
    private String title;
    private GuiTextField field;
    private int rows;
    private int scroll;
    private int consumed = -1;
    private boolean dragging;
    private int dragOffset;
    private int history = -1;
    private String draft = "";
    private int noticeTicks;
    private String notice;
    private GridOrderDialog dialog;

    public static GridScreen create(GridContainer menu) {
        return switch (menu.context.id) {
            case "crafting_grid" -> new Crafting(menu);
            case "pattern_grid" -> new Pattern(menu);
            default -> new GridScreen(menu);
        };
    }

    @SideOnly(Side.CLIENT)
    public static final class Crafting extends GridScreen {

        public Crafting(GridContainer menu) {
            super(menu);
        }
    }

    @SideOnly(Side.CLIENT)
    public static final class Pattern extends GridScreen {

        public Pattern(GridContainer menu) {
            super(menu);
        }
    }

    public GridScreen(GridContainer menu) {
        super(menu);
        this.menu = menu;
        catalog = menu.catalog;
        view = new GridView(catalog, prefs);
        background = texture(menu.portable ? "portable_grid" : menu.editor ? "crafting_grid" : "grid");
        bottom = menu.editor ? 156 : 99;
        xSize = 193;
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(RefinedStorage.MODID, "textures/gui/grid/" + name + ".png");
    }

    static String text(String key, Object... args) {
        return StatCollector.translateToLocalFormatted("refinedstorage.grid." + key, args);
    }

    static String exact(long amount, boolean fluid) {
        return NumberFormat.getIntegerInstance()
            .format(amount) + (fluid ? " mB" : "");
    }

    static boolean inside(int x, int y, int left, int top, int w, int h) {
        return x >= left && y >= top && x < left + w && y < top + h;
    }

    @Override
    public void initGui() {
        rows = prefs.rows((height - GRID_START - bottom - 8) / CELL);
        ySize = GRID_START + rows * CELL + bottom;
        int offset = (rows - GridContainer.DEFAULT_ROWS) * CELL;
        for (int i = menu.portable ? 1 : 0; i < menu.inventorySlots.size(); i++) {
            menu.getSlot(i).yDisplayPosition += offset - menu.offset;
        }
        menu.offset = offset;
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        ItemStack stack = menu.context.handheld ? menu.context.held() : null;
        if (stack == null) stack = RSContent.stack(menu.context.id, 1);
        title = stack == null ? "" : GridView.plain(stack.getDisplayName());
        String query = field == null && RSGridConfig.rememberSearchQuery && !menu.monitor ? prefs.lastSearch : search();
        boolean focus = field == null ? prefs.get(GridPreferences.FOCUS) != 0 : field.isFocused();
        field = new GuiTextField(fontRendererObj, 95, 7, 71, 10);
        field.setMaxStringLength(256);
        field.setEnableBackgroundDrawing(false);
        field.setFocused(focus);
        field.setText(query);
        view.search(field.getText());
    }

    @Override
    public void onGuiClosed() {
        if (RSGridConfig.rememberSearchQuery && !menu.monitor) prefs.lastSearch = search();
        prefs.remember(search());
        prefs.save();
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    public String search() {
        return field == null ? "" : field.getText();
    }

    public void search(String value) {
        if (field == null || value == null || value.equals(search())) return;
        field.setText(value);
        changedSearch();
    }

    private void changedSearch() {
        scroll = 0;
        history = -1;
        view.search(search());
    }

    public boolean searching() {
        return field != null && field.isFocused() && !modal();
    }

    public boolean modal() {
        return dialog != null || menu.matrix.editingAmount();
    }

    public int syncSearch() {
        return prefs.get(GridPreferences.SYNC);
    }

    public boolean overlaps(int x, int y, int width, int height) {
        return dialog != null
            || x + width > guiLeft - 27 && y + height > guiTop && x < guiLeft + xSize && y < guiTop + ySize;
    }

    public boolean ready() {
        return catalog.ready && catalog.online;
    }

    public long stored(RSKey key) {
        GridCatalog.Entry entry = catalog.entries.get(key);
        return entry == null ? 0 : entry.amount();
    }

    public Iterable<RSKey> keys() {
        return Collections.unmodifiableSet(catalog.entries.keySet());
    }

    public boolean craftable(RSKey key) {
        GridCatalog.Entry entry = catalog.entries.get(key);
        return entry != null && entry.craftable();
    }

    public void pull(RSKey key, int amount) {
        if (modal() || menu.monitor || amount <= 0 || key == null || key.isFluid()) return;
        take(key, true, false, Math.min(amount, key.limit()), false);
    }

    public RSKey keyAt(int x, int y) {
        if (modal()) return null;
        x -= guiLeft;
        y -= guiTop;
        return inGrid(x, y) ? cell(x, y) : MatrixView.resource(menu.matrix, x, y);
    }

    public boolean drop(int x, int y, RSKey key, long amount) {
        if (key == null || modal() || menu.monitor) return false;
        x -= guiLeft;
        y -= guiTop;
        if (MatrixView.drop(menu.matrix, x, y, key, amount)) return true;
        if (!inGrid(x, y) && !inSearch(x, y)) return false;
        search(
            GridView.plain(key.name())
                .replace("\"", ""));
        return true;
    }

    private boolean inGrid(int x, int y) {
        return inside(x, y, LEFT, GRID_START, COLUMNS * CELL, rows * CELL);
    }

    private boolean inSearch(int x, int y) {
        return inside(x, y, 78, 4, 91, 14);
    }

    private RSKey cell(int x, int y) {
        int row = (y - GRID_START) / CELL;
        int col = (x - LEFT) / CELL;
        if (showPins()) {
            if (row == 0) return col < pinned.size() ? pinned.get(col) : null;
            row--;
        }
        return view.get((scroll + row) * COLUMNS + col);
    }

    private int maxScroll() {
        return Math.max(0, (view.size() + COLUMNS - 1) / COLUMNS - rows + (showPins() ? 1 : 0));
    }

    private boolean showPins() {
        return view.showPins(rows, !pinned.isEmpty());
    }

    void craftingStarted(RSKey target) {
        if (target == null || prefs.pins.contains(target) || sessionPins.contains(target)) return;
        if (sessionPins.size() == COLUMNS) sessionPins.remove(0);
        sessionPins.add(target);
    }

    private void updatePins() {
        if (catalog.reset) sessionPins.clear();
        for (RSKey key : catalog.progress.keySet()) craftingStarted(key);
        pinned.clear();
        pinned.addAll(prefs.pins);
        for (int i = sessionPins.size() - 1; i >= 0 && pinned.size() < COLUMNS; --i) {
            RSKey key = sessionPins.get(i);
            if (!pinned.contains(key)) pinned.add(key);
        }
    }

    private void scrollTo(int value) {
        scroll = Math.max(0, Math.min(maxScroll(), value));
    }

    private int optionY(int option) {
        if (option == GridPreferences.REDSTONE && catalog.redstone < 0 || option == GridPreferences.SYNC && !nei) {
            return -100;
        }
        int index = option - (catalog.redstone < 0 ? 1 : 0) - (!nei && option > GridPreferences.SYNC ? 1 : 0);
        return (menu.portable ? 30 : 3) + index * 18;
    }

    private int mode(int option) {
        return option == GridPreferences.REDSTONE ? catalog.redstone : prefs.get(option);
    }

    private int optionAt(int x, int y) {
        for (int i = 0; i <= GridPreferences.SIZE; i++) {
            int top = optionY(i);
            if (top >= 0 && inside(x, y, -20, top, 18, 18)) return i;
        }
        return -1;
    }

    private void option(int option, int step) {
        if (option == GridPreferences.REDSTONE) {
            NBTTagCompound payload = new NBTTagCompound();
            payload.setInteger("mode", Math.floorMod(catalog.redstone + step, 3));
            menu.send("redstone", payload);
            return;
        }
        prefs.cycle(option, step);
        if (option == GridPreferences.SIZE) initGui();
        if (option <= GridPreferences.SORT) {
            view.rebuild();
            scroll = 0;
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        field.updateCursorCounter();
        if (noticeTicks > 0) noticeTicks--;
        if (menu.message != null) {
            showNotice(menu.message);
            menu.message = null;
        }
        if (catalog.open != 0) {
            GridCatalog.Entry target = catalog.byId(catalog.open);
            catalog.open = 0;
            if (target != null) openOrder(target);
        }
        if (dialog != null) dialog.tick();
    }

    void showNotice(String message) {
        notice = text(message);
        noticeTicks = 55;
    }

    private void openOrder(GridCatalog.Entry entry) {
        field.setFocused(false);
        dialog = new GridOrderDialog(this, menu, fontRendererObj, entry);
    }

    /** NEI may suggest a missing ingredient. The player still confirms the server preview. */
    public boolean openOrder(RSKey target, int amount) {
        if (modal() || menu.monitor || menu.portable || !ready() || amount <= 0 || !craftable(target)) return false;
        openOrder(catalog.entries.get(target));
        dialog.initialAmount(amount);
        return true;
    }

    void closeOrder() {
        dialog = null;
        if (menu.monitor) mc.thePlayer.closeScreen();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        updatePins();
        view.update(
            RSGridConfig.preventSortingWhileShiftIsDown && isShiftKeyDown(),
            MatrixView.filter(menu.matrix, mouseX - guiLeft, mouseY - guiTop));
        scrollTo(scroll);
        boolean overlay = dialog != null;
        super.drawScreen(overlay ? -1000 : mouseX, overlay ? -1000 : mouseY, partialTicks);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        try {
            if (overlay) {
                drawRect(0, 0, width, height, 0xa0000000);
                dialog.draw(mouseX, mouseY);
            } else {
                if (noticeTicks > 0) {
                    int half = Math.min(width - 10, fontRendererObj.getStringWidth(notice)) / 2;
                    drawRect(
                        width / 2 - half - 4,
                        guiTop + ySize - 25,
                        width / 2 + half + 4,
                        guiTop + ySize - 10,
                        0xe01b2029);
                    drawCenteredString(fontRendererObj, notice, width / 2, guiTop + ySize - 22, 0xffffff);
                }
                List<String> lines = tooltip(mouseX - guiLeft, mouseY - guiTop);
                if (!lines.isEmpty()) drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float delta, int mouseX, int mouseY) {
        GL11.glPushMatrix();
        GL11.glTranslatef(guiLeft, guiTop, 0);
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(background);
        drawTexturedModalRect(0, 0, 0, 0, xSize, GRID_START);
        for (int i = 0; i < rows; i++) {
            int v = i == 0 ? 19 : i == rows - 1 ? 55 : 37;
            drawTexturedModalRect(0, GRID_START + i * CELL, 0, v, xSize, CELL);
        }
        if (rows == 1) drawTexturedModalRect(0, GRID_START + CELL - 1, 0, 72, xSize, 1);
        drawTexturedModalRect(0, GRID_START + rows * CELL, 0, 73, xSize, bottom);
        if (menu.portable) drawTexturedModalRect(-27, 3, 226, 0, 30, 26);
        if (menu.context.id.equals("crafting_grid")) {
            // The stock area in the RS2 artwork is flat. Reuse the nine inventory slots from this atlas.
            for (int i = 0; i < rows; i++) {
                drawTexturedModalRect(LEFT, GRID_START + i * CELL, LEFT, 146, COLUMNS * CELL, CELL);
            }
        }
        MatrixView.background(menu.matrix);
        GL11.glPopMatrix();
    }

    private void sprite(int x, int y, int u, int v, int width, int height) {
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(CONTROLS);
        drawTexturedModalRect(x, y, u, v, width, height);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        int x = mouseX - guiLeft;
        int y = mouseY - guiTop;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            fontRendererObj.drawString(fontRendererObj.trimStringToWidth(title, 69), 8, 7, 0x404040);
            sprite(79, 5, 0, 162, 12, 12);
            field.setTextColor(view.invalid() ? 0xff9999 : 0xffffff);
            field.drawTextBox();
            if (menu.refund != null || catalog.skipped > 0) sprite(175, 6, 48, 162, 10, 10);
            int caption = ySize - 94;
            fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"), 8, caption, 0x404040);
            String count = Integer.toString(view.size());
            if (catalog.remaining > 0 || view.pending() > 0) count += " …";
            fontRendererObj.drawString(count, 168 - fontRendererObj.getStringWidth(count), caption, 0x404040);
            for (int i = 0; i <= GridPreferences.SIZE; i++) {
                int top = optionY(i);
                if (top < 0) continue;
                sprite(-20, top, optionAt(x, y) == i ? 18 : 0, 128, 18, 18);
                sprite(-19, top + 1, mode(i) * 16, i * 16, 16, 16);
            }
            int max = maxScroll();
            int position = max == 0 ? 0 : (int) ((long) scroll * (rows * CELL - 17) / max);
            int thumb = GRID_START + 1 + (max > 0 && dragging && RSGridConfig.smoothScrolling ? dragOffset : position);
            sprite(BAR, thumb, max == 0 ? 24 : dragging ? 12 : 0, 146, 12, 15);
            if (menu.portable && catalog.capacity > 0) {
                int level = (int) Math.min(70, 70d * catalog.energy / catalog.capacity);
                sprite(172, ySize - 10 - level, 80, 70 - level, 16, level);
            }
            drawStock(x, y);
            MatrixView.draw(menu.matrix, x, y);
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void drawStock(int x, int y) {
        boolean pins = showPins();
        if (pins) drawRect(8, GRID_START + 1, 168, GRID_START + CELL, 0x5549bbdd);
        for (int i = 0; i < rows * COLUMNS; i++) {
            int left = LEFT + i % COLUMNS * CELL;
            int top = GRID_START + i / COLUMNS * CELL;
            RSKey key = cell(left, top);
            if (key == null) continue;
            GridCatalog.Entry entry = catalog.entries.get(key);
            if (entry != null && (entry.craftable() || entry.inventoryPattern())) {
                drawRect(left + 1, top + 1, left + 17, top + 17, 0x55ff9800);
            }
            icon(key, left + 1, top + 1);
            long amount = stored(key);
            if (amount > 0 || !craftable(key)) {
                String label = GridAmounts.compact(amount, key.isFluid());
                int width = fontRendererObj.getStringWidth(label);
                float scale = Math.min(RSGridConfig.largeFont ? 1f : 0.75f, 16f / Math.max(1, width));
                GL11.glPushMatrix();
                GL11.glTranslatef(left + 17, top + 17 - Math.round(8 * scale), 0);
                GL11.glScalef(scale, scale, 1);
                fontRendererObj.drawStringWithShadow(label, -width, 0, amount > 0 ? 0xffffff : 0xff7777);
                GL11.glPopMatrix();
            }
            if (craftable(key)) sprite(left + 1, top + 1, 32, 162, 9, 9);
            if (pins && i < COLUMNS && catalog.progress.containsKey(key)) {
                int progress = catalog.progress.get(key);
                drawRect(left + 1, top + 16, left + 17, top + 17, 0xff404040);
                drawRect(left + 1, top + 16, left + 1 + progress * 16 / 100, top + 17, 0xff55ff88);
            }
            if (inside(x, y, left, top, CELL, CELL)) drawRect(left + 1, top + 1, left + 17, top + 17, 0x77ffffff);
        }
        if (view.size() == 0 && !pins) {
            String state = !catalog.online ? "offline"
                : view.invalid() ? "invalid" : !catalog.ready || view.pending() > 0 ? "loading" : "empty";
            String summary = text(state);
            fontRendererObj.drawString(
                summary,
                88 - fontRendererObj.getStringWidth(summary) / 2,
                GRID_START + rows * CELL / 2 - 4,
                0x555555);
        }
    }

    void icon(RSKey key, int x, int y) {
        GL11.glColor4f(1, 1, 1, 1);
        if (key.isFluid()) {
            FluidStack fluid = key.fluid(1000);
            IIcon icon = fluid.getFluid()
                .getIcon(fluid);
            if (icon == null) {
                fontRendererObj.drawString("?", x + 5, y + 4, 0x555555);
                return;
            }
            int color = fluid.getFluid()
                .getColor(fluid);
            mc.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            GL11.glColor3f(((color >> 16) & 255) / 255f, ((color >> 8) & 255) / 255f, (color & 255) / 255f);
            drawTexturedModelRectFromIcon(x, y, icon, 16, 16);
        } else {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            RenderHelper.enableGUIStandardItemLighting();
            ItemStack stack = key.item(1);
            itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x, y);
            itemRender.renderItemOverlayIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x, y);
            RenderHelper.disableStandardItemLighting();
            GL11.glDisable(GL11.GL_DEPTH_TEST);
        }
        GL11.glColor4f(1, 1, 1, 1);
    }

    private List<String> tooltip(int x, int y) {
        if (menu.matrix.editingAmount()) return Collections.emptyList();
        List<String> lines = new ArrayList<>();
        int option = optionAt(x, y);
        if (option >= 0) lines.add(text(prefs.key(option, mode(option))));
        else if (inSearch(x, y)) {
            lines.add(text("search"));
            lines.add(text("operators"));
        } else if (inside(x, y, BAR, 4, 13, 14)) {
            RSKey key = menu.refund == null ? null : RSKey.read(menu.refund);
            if (key != null) {
                lines.add(key.name() + "  " + exact(menu.refund.getInteger("amount"), true));
                lines.add(text("recover"));
            }
            if (catalog.skipped > 0) lines.add(text("skipped", catalog.skipped));
        } else if (inside(x, y, 6, 3, 70, 15) || menu.portable && inside(x, y, 171, ySize - 81, 18, 72)) {
            lines.add(title);
            if (catalog.capacity > 0) lines.add(text("energy", catalog.energy, catalog.capacity));
        } else if (inGrid(x, y)) {
            RSKey key = cell(x, y);
            if (key != null) {
                GridCatalog.Entry entry = catalog.entries.get(key);
                lines.addAll(GridView.tooltip(key));
                lines.add(text("stock", exact(stored(key), key.isFluid())));
                if (entry != null && !entry.actor()
                    .isEmpty()) lines.add(text("actor", entry.actor()));
                if (craftable(key)) lines.add(text("craft"));
                else if (entry != null && entry.inventoryPattern()) lines.add(text("inventory_pattern"));
                if (catalog.progress.containsKey(key)) lines.add(text("progress", catalog.progress.get(key)));
                if (key.isFluid()) lines.add(text("fill"));
                lines.add(text(prefs.pins.contains(key) ? "unpin" : "pin"));
            }
        } else return MatrixView.tooltip(menu.matrix, x, y);
        return lines;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        int x = mouseX - guiLeft;
        int y = mouseY - guiTop;
        consumed = button;
        if (dialog != null) {
            dialog.click(mouseX, mouseY, button);
            return;
        }
        if (menu.monitor) {
            mc.thePlayer.closeScreen();
            return;
        }
        if (menu.matrix.editingAmount() && MatrixView.click(menu.matrix, x, y, button)) return;
        if (inSearch(x, y)) {
            if (button == 1) search("");
            field.mouseClicked(x, y, button);
            field.setFocused(true);
            return;
        }
        if (field.isFocused()) prefs.remember(search());
        field.setFocused(false);
        if (MatrixView.click(menu.matrix, x, y, button)) return;
        int option = optionAt(x, y);
        if (option >= 0) {
            option(option, button == 1 ? -1 : 1);
            return;
        }
        if (menu.portable && inside(x, y, -27, 3, 30, 26)) {
            if (inside(x, y, -20, 7, 18, 18) && (button == 0 || button == 1)) {
                handleMouseClick(menu.getSlot(0), 0, button, isShiftKeyDown() ? 1 : 0);
            }
            return;
        }
        if (inside(x, y, BAR, 4, 13, 14) && menu.refund != null) {
            menu.send("recover");
            return;
        }
        if (inside(x, y, BAR, GRID_START, 12, rows * CELL)) {
            dragging = button == 0;
            if (dragging) drag(y);
            return;
        }
        if (inGrid(x, y)) {
            RSKey target = cell(x, y);
            if (button == 2 && target != null) {
                draggedPin = target;
                fromPins = showPins() && y < GRID_START + CELL;
                pinX = x;
                pinY = y;
            } else clickStock(target, button);
            return;
        }
        consumed = -1;
        super.mouseClicked(mouseX, mouseY, button);
    }

    private void clickStock(RSKey key, int button) {
        if (button != 0 && button != 1) return;
        GridCatalog.Entry entry = catalog.entries.get(key);
        ItemStack cursor = mc.thePlayer.inventory.getItemStack();
        if (cursor == null && entry != null && entry.craftable() && (isCtrlKeyDown() || entry.amount() <= 0)) {
            openOrder(entry);
        } else if (entry != null && key.isFluid()
            && (cursor == null || button == 0 && RSFluids.contained(cursor) == null)) {
                NBTTagCompound payload = new NBTTagCompound();
                payload.setInteger("id", entry.id());
                payload.setBoolean("inventory", isShiftKeyDown());
                payload.setBoolean("carried", cursor != null);
                menu.send("fill", payload);
            } else if (cursor != null) {
                NBTTagCompound payload = new NBTTagCompound();
                payload.setBoolean("single", button == 1);
                menu.send("store", payload);
            } else if (entry != null) take(key, isShiftKeyDown(), button == 1, Integer.MAX_VALUE, false);
    }

    private void take(RSKey key, boolean inventory, boolean half, int count, boolean topUp) {
        GridCatalog.Entry entry = catalog.entries.get(key);
        if (entry == null || entry.amount() <= 0 || key.isFluid()) return;
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("id", entry.id());
        payload.setBoolean("inventory", inventory);
        payload.setBoolean("half", half);
        payload.setInteger("count", count);
        payload.setBoolean("topUp", topUp);
        menu.send("take", payload);
    }

    private void store(Slot slot, boolean single) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("slot", slot.slotNumber);
        tag.setBoolean("single", single);
        menu.send("slot", tag);
    }

    @Override
    protected void handleMouseClick(Slot slot, int slotId, int button, int mode) {
        if (modal() || menu.monitor) return;
        if (mode == 1 && menu.depositOnShift(slot)) store(slot, false);
        else super.handleMouseClick(slot, slotId, button, mode);
    }

    private void drag(int y) {
        dragOffset = Math.min(rows * CELL - 17, Math.max(0, y - GRID_START - 8));
        float fraction = (float) dragOffset / (rows * CELL - 17);
        scrollTo(Math.round(fraction * maxScroll()));
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long time) {
        if (dragging) drag(y - guiTop);
        else if (consumed != button && !modal()) super.mouseClickMove(x, y, button, time);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int state) {
        dragging = false;
        if (state == 2 && draggedPin != null) {
            int left = x - guiLeft;
            int top = y - guiTop;
            boolean click = Math.abs(left - pinX) < 4 && Math.abs(top - pinY) < 4;
            boolean toPins = inside(left, top, LEFT, GRID_START, COLUMNS * CELL, CELL);
            boolean manual = prefs.pins.contains(draggedPin);
            if (!modal() && (click || (fromPins && !toPins && manual) || (!fromPins && toPins && !manual))) {
                if (!prefs.togglePin(draggedPin)) showNotice("pin_limit");
                else sessionPins.remove(draggedPin);
            }
            draggedPin = null;
        }
        if (consumed == state || modal()) {
            consumed = -1;
            return;
        }
        super.mouseMovedOrUp(x, y, state);
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int delta = Integer.signum(Mouse.getEventDWheel());
        if (delta == 0) return;
        if (dialog != null) {
            dialog.wheel(delta);
            return;
        }
        int x = Mouse.getEventX() * width / mc.displayWidth - guiLeft;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1 - guiTop;
        if (menu.monitor || MatrixView.wheel(menu.matrix, x, y, delta)) return;
        if (inGrid(x, y) && (isShiftKeyDown() || isCtrlKeyDown())) {
            RSKey key = cell(x, y);
            GridCatalog.Entry entry = catalog.entries.get(key);
            if (entry == null || key.isFluid()) return;
            if (delta < 0) take(key, isShiftKeyDown(), false, 1, true);
            else if (isShiftKeyDown()) {
                NBTTagCompound payload = new NBTTagCompound();
                payload.setInteger("id", entry.id());
                menu.send("putOne", payload);
            }
        } else if (inside(x, y, LEFT, GRID_START, 180, rows * CELL)) scrollTo(scroll - delta);
        else if (isShiftKeyDown()) {
            for (int i = menu.firstPlayer; i < menu.inventorySlots.size(); i++) {
                Slot slot = menu.getSlot(i);
                if (!inside(x, y, slot.xDisplayPosition, slot.yDisplayPosition, 16, 16) || !slot.getHasStack())
                    continue;
                if (delta < 0) pull(RSKey.of(slot.getStack()), 1);
                else store(slot, true);
                return;
            }
        }
    }

    @Override
    protected void keyTyped(char typed, int code) {
        if (dialog != null) {
            dialog.key(typed, code);
            return;
        }
        if (menu.matrix.editingAmount() && MatrixView.key(menu.matrix, typed, code)) return;
        if (code == Keyboard.KEY_TAB || RSWirelessKeys.focus(code) || isCtrlKeyDown() && code == Keyboard.KEY_F) {
            field.setFocused(true);
            field.setCursorPositionEnd();
            field.setSelectionPos(0);
            return;
        }
        if (field.isFocused()) {
            if (code == Keyboard.KEY_ESCAPE || code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
                prefs.remember(search());
                field.setFocused(false);
            } else if (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) {
                if (history < 0) draft = search();
                int index = Math
                    .max(-1, Math.min(prefs.history.size() - 1, history + (code == Keyboard.KEY_UP ? 1 : -1)));
                search(index < 0 ? draft : prefs.history.get(index));
                history = index;
            } else {
                String before = search();
                field.textboxKeyTyped(typed, code);
                if (!before.equals(search())) changedSearch();
            }
            return;
        }
        if (!MatrixView.key(menu.matrix, typed, code)) super.keyTyped(typed, code);
    }
}
