package com.refinedmods.refinedstorage.legacy.monitor;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.inventory.Slot;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class MonitorScreen extends GuiContainer {

    private static final ResourceLocation SPRITES = texture("sprites");
    private static final ResourceLocation MONITOR = texture("autocrafting_monitor");
    private static final ResourceLocation MANAGER = texture("autocrafter_manager");
    private static final String[] REDSTONE = { "ignore", "high", "low" };
    static final int TEXT = 0x404040;

    final MonitorContainer menu;
    final List<String> tip = new ArrayList<>();
    private final TaskPage tasks;
    private final CrafterPage crafters;
    private boolean claimed;
    private boolean restoreRepeat;
    private boolean initialized;
    int mx;
    int my;

    public MonitorScreen(MonitorContainer menu) {
        super(menu);
        this.menu = menu;
        crafters = menu.manager ? new CrafterPage(this) : null;
        tasks = menu.manager ? null : new TaskPage(this);
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(RefinedStorage.MODID, "textures/gui/monitor/" + name + ".png");
    }

    @Override
    public void initGui() {
        if (menu.manager) {
            xSize = MonitorContainer.SIDEBAR + 193;
            ySize = crafters.resize(height);
            if (!initialized) restoreRepeat = Keyboard.areRepeatEventsEnabled();
            Keyboard.enableRepeatEvents(true);
            initialized = true;
        } else {
            tasks.panel = Math.max(66, Math.min(87, width - 254));
            xSize = tasks.panel + 254;
            ySize = 231;
        }
        super.initGui();
        if (crafters != null) crafters.init();
    }

    @Override
    public void onGuiClosed() {
        if (initialized) {
            Keyboard.enableRepeatEvents(restoreRepeat);
            crafters.closed();
        }
        super.onGuiClosed();
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (menu.noticeTicks > 0) menu.noticeTicks--;
        if (crafters != null) crafters.tick();
        else tasks.tick();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GL11.glColor4f(1, 1, 1, 1);
        if (menu.manager) {
            mc.getTextureManager()
                .bindTexture(MANAGER);
            int x = guiLeft + MonitorContainer.SIDEBAR;
            drawTexturedModalRect(x, guiTop, 0, 0, 193, 19);
            int rows = crafters.visibleRows;
            for (int i = 0; i < rows; ++i) {
                int v = i == 0 ? 19 : (i == rows - 1 ? 55 : 37);
                drawTexturedModalRect(x, guiTop + 19 + 18 * i, 0, v, 193, 18);
            }
            drawTexturedModalRect(x, guiTop + 19 + 18 * rows, 0, 73, 193, 99);
        } else {
            // Shrink only the middle of the seven-task selector on a 320 px scaled GUI.
            int split = tasks.panel - 15;
            sprite(guiLeft, guiTop, 0, 64, split, 183);
            sprite(guiLeft + split, guiTop, 72, 64, 19, 183);
            mc.getTextureManager()
                .bindTexture(MONITOR);
            drawTexturedModalRect(guiLeft + tasks.panel, guiTop, 0, 0, 254, 231);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        locate(mouseX, mouseY);
        tip.clear();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        if (menu.manager) crafters.draw();
        else tasks.draw();
        if (menu.noticeTicks > 0) {
            String message = fit(t(menu.notice), xSize - 16);
            int y = menu.manager ? ySize - 111 : 188;
            drawRect(4, y - 2, xSize - 4, y + 11, 0xE6332222);
            centered(message, xSize / 2, y, 0xFFFFC7);
        }
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (tip.isEmpty() || mc.thePlayer.inventory.getItemStack() != null) return;
        List<String> lines = new ArrayList<>();
        int max = Math.min(280, Math.max(mouseX, width - mouseX) - 24);
        for (String line : tip) {
            lines.addAll(fontRendererObj.listFormattedStringToWidth(line, max));
            if (lines.size() >= (height - 16) / 10) break;
        }
        int count = Math.min(lines.size(), (height - 16) / 10);
        drawHoveringText(lines.subList(0, count), mouseX, Math.max(18, mouseY), fontRendererObj);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        locate(x, y);
        claimed = crafters != null ? crafters.click(button) : tasks.click(button);
        if (!claimed) super.mouseClicked(x, y, button);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (!claimed) {
            super.mouseClickMove(x, y, button, elapsed);
            return;
        }
        locate(x, y);
        if (crafters != null) crafters.drag();
        else tasks.drag();
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (!claimed) {
            super.mouseMovedOrUp(x, y, button);
            return;
        }
        if (button >= 0) {
            claimed = false;
            if (crafters != null) crafters.dragging = false;
            else tasks.release();
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        locate(Mouse.getEventX() * width / mc.displayWidth, height - 1 - Mouse.getEventY() * height / mc.displayHeight);
        int delta = wheel > 0 ? -1 : 1;
        if (crafters != null) crafters.scroll(delta);
        else tasks.scroll(delta);
    }

    @Override
    protected void keyTyped(char character, int code) {
        if (crafters != null && crafters.key(character, code)) return;
        super.keyTyped(character, code);
    }

    @Override
    protected void handleMouseClick(Slot slot, int slotId, int button, int type) {
        if (crafters != null && type == 1 && slot != null && crafters.quick(slot)) return;
        super.handleMouseClick(slot, slotId, button, type);
    }

    private void locate(int mouseX, int mouseY) {
        mx = mouseX - guiLeft;
        my = mouseY - guiTop;
    }

    boolean hit(int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    void sprite(int x, int y, int u, int v, int w, int h) {
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(SPRITES);
        drawTexturedModalRect(x, y, u, v, w, h);
    }

    void icon(RSKey key, int x, int y) {
        if (key == null) return;
        if (key.isFluid()) {
            FluidStack fluid = key.fluid(1000);
            IIcon icon = fluid.getFluid()
                .getIcon(fluid);
            if (icon == null) {
                sprite(x + 2, y + 2, 180, 32, 12, 12);
                return;
            }
            int rgb = fluid.getFluid()
                .getColor(fluid);
            mc.getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
            GL11.glColor4f((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f, 1);
            drawTexturedModelRectFromIcon(x, y, icon, 16, 16);
        } else {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), key.item(1), x, y);
            RenderHelper.disableStandardItemLighting();
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
        }
        GL11.glColor4f(1, 1, 1, 1);
    }

    void redstone(int x, int y) {
        if (menu.context.wireless) return;
        int mode = Math.min(2, Math.max(0, menu.state.getInteger("redstone")));
        side(x, y, 0, mode);
        if (hit(x, y, 18, 18)) {
            tip.add(t("redstone." + REDSTONE[mode]));
            if (!menu.state.getBoolean("configure")) tip.add(t("denied"));
        }
    }

    void side(int x, int y, int row, int mode) {
        drawRect(x, y, x + 18, y + 18, 0xFFCDCDCD);
        sprite(x, y, hit(x, y, 18, 18) ? 114 : 96, 64, 18, 18);
        sprite(x + 1, y + 1, 96 + mode * 16, 84 + row * 16, 16, 16);
    }

    void scrollbar(int x, int y, int height, int index, int max, boolean clicked) {
        int offset = max <= 0 ? 0 : (int) Math.round((height - 15) * (double) index / max);
        sprite(x, y + offset, max <= 0 ? 156 : (clicked ? 144 : 132), 64, 12, 15);
    }

    int scrollPosition(int y, int height, int max) {
        double fraction = (my - y - 7) / (double) (height - 15);
        return (int) Math.round(max * Math.min(1, Math.max(0, fraction)));
    }

    void button(int x, int y, int w, String label, boolean enabled) {
        int color = enabled ? (hit(x, y, w, 18) ? 0xFF436D85 : 0xFF667783) : 0xFF979797;
        drawRect(x, y, x + w, y + 18, 0xFF454545);
        drawRect(x + 1, y + 1, x + w - 1, y + 17, color);
        drawRect(x + 1, y + 1, x + w - 1, y + 2, 0x70FFFFFF);
        centered(fit(label, w - 6), x + w / 2, y + 5, enabled ? 0xFFFFFF : 0xCCCCCC);
    }

    FontRenderer font() {
        return fontRendererObj;
    }

    String fit(String text, int limit) {
        if (fontRendererObj.getStringWidth(text) <= limit) return text;
        return fontRendererObj.trimStringToWidth(text, limit - fontRendererObj.getStringWidth("...")) + "...";
    }

    void centered(String text, int x, int y, int color) {
        fontRendererObj.drawString(text, x - fontRendererObj.getStringWidth(text) / 2, y, color);
    }

    static String t(String key, Object... args) {
        return I18n.format("refinedstorage.monitor." + key, args);
    }

    static String displayName(RSKey key) {
        try {
            return key.name();
        } catch (RuntimeException ignored) {
            return key.registryName();
        }
    }
}
