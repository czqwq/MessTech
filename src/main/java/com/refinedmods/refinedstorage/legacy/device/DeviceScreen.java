package com.refinedmods.refinedstorage.legacy.device;

import static com.refinedmods.refinedstorage.legacy.device.DeviceLayout.LEFT;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.compact;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.number;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.tr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Refined Storage device panels, with a second real input row for Forge's sided interface inventory. */
@SideOnly(Side.CLIENT)
public final class DeviceScreen extends GuiContainer {

    static final ResourceLocation CONTROLS = texture("controls");
    private final DeviceContainer menu;
    private final DeviceLayout layout;
    private final RSNode node;
    private final ResourceLocation background;
    private final DevicePanel panel;
    private final List<String> tooltip = new ArrayList<>();
    private DeviceEditor editor;
    private boolean consumed;
    private int mouseX;
    private int mouseY;

    public DeviceScreen(DeviceContainer menu) {
        super(menu);
        this.menu = menu;
        this.node = menu.node;
        layout = menu.layout;
        background = texture(layout.texture);
        panel = new DevicePanel(this, menu);
        xSize = layout.totalWidth();
        ySize = layout.height;
    }

    private static ResourceLocation texture(String name) {
        return new ResourceLocation(RefinedStorage.MODID, "textures/gui/device/" + name + ".png");
    }

    @Override
    public void initGui() {
        super.initGui();
        if (editor != null) editor.position(width, height);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        bind(background);
        drawTexturedModalRect(guiLeft + LEFT, guiTop, 0, 0, layout.width, layout.height);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        mouseX = x - guiLeft;
        mouseY = y - guiTop;
        tooltip.clear();
        String title = StatCollector.translateToLocal("tile.refinedstorage." + node.id + ".name");
        if (node.is("autocrafter") && !node.config.getString("name")
            .isEmpty()) {
            title = node.config.getString("name");
        }
        text(title, 8, 6, 148, 0x404040);
        text(StatCollector.translateToLocal("container.inventory"), 8, layout.inventoryY() - 12, 72, 0x404040);
        panel.draw();
        drawOptions();
        drawResources();
        drawSlotHints();
    }

    @Override
    public void drawScreen(int x, int y, float ticks) {
        super.drawScreen(x, y, ticks);
        if (editor != null) {
            editor.draw(mc, width, height, x, y);
            String hint = editor.hint(x, y);
            if (hint != null) drawHoveringText(Collections.singletonList(hint), x, y, fontRendererObj);
        } else if (!tooltip.isEmpty() && contextStack() == null) {
            drawHoveringText(tooltip, x, y, fontRendererObj);
        }
    }

    @Override
    protected void renderToolTip(ItemStack stack, int x, int y) {
        if (editor == null) super.renderToolTip(stack, x, y);
    }

    private ItemStack contextStack() {
        return menu.context.player.inventory.getItemStack();
    }

    private void drawOptions() {
        for (int i = 0; i < menu.options.size(); i++) {
            DeviceOption option = menu.options.get(i);
            int x = optionX(i);
            int y = optionY(i);
            int value = option.value(node);
            boolean hover = over(x, y, 18, 18);
            boolean enabled = menu.editable && menu.enabled(option);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            drawRect(x, y, x + 18, y + 18, enabled ? 0xFFC6C6C6 : 0xFF969696);
            sprite(hover && enabled ? 1 : 0, x, y);
            if (option == DeviceOption.COMPARE) {
                drawCenteredString(fontRendererObj, DeviceText.compare(value), x + 9, y + 5, 0xFFFFFF);
            } else {
                int variation = value >= 0 && value < option.choices ? value : 0;
                sprite(option.sprite + variation, x, y);
            }
            if (!enabled) drawRect(x, y, x + 18, y + 18, 0x80808080);
            if (hover && enabled) drawRect(x, y, x + 18, y + 18, 0x30FFFFFF);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            if (hover) optionTooltip(option, value);
        }
    }

    private int optionX(int i) {
        return i < 6 || layout != DeviceLayout.RELAY ? 1 : LEFT + layout.width + 1;
    }

    private int optionY(int i) {
        return 5 + (layout == DeviceLayout.RELAY ? i % 6 : i) * 18;
    }

    private void optionTooltip(DeviceOption option, int value) {
        tip(tr(option.label));
        if (option == DeviceOption.PRIORITIES) {
            DeviceOption active = option.priorityMode(priorityMode());
            for (DeviceOption direction : new DeviceOption[] { DeviceOption.INSERT, DeviceOption.EXTRACT }) {
                String color = active == direction || active == option ? "§b" : "§7";
                tip(color + tr(direction.label) + "  " + number(direction.value(node)));
            }
        } else if (option.choices > 0) tip("§b" + tr(option.label + "." + value));
        else if (option == DeviceOption.NAME) tip("§b" + node.config.getString("name"));
        else tip("§b" + number(value));
        if (!menu.editable) tip("§c" + tr("readOnly"));
        else if (option == DeviceOption.VOID) {
            tip("§c" + tr("void.help"));
            tip("§7" + tr("void.reset"));
        } else if (option == DeviceOption.LOCK && !menu.enabled(option)) tip("§7" + tr("lock.head"));
        else if (option == DeviceOption.ENERGY && !menu.details.getBoolean("energyRequired"))
            tip("§7" + tr("relay.noEnergy"));
        else if (!menu.enabled(option)) tip("§7" + tr("relay.disabled"));
        else if (option == DeviceOption.FILTER && value == 0 && !DeviceOption.hasAllowList(node))
            tip("§c" + tr("relay.filter"));
        else if (option == DeviceOption.FILTER && node.is("relay")) tip("§7" + tr("relay.filter"));
        else if (option == DeviceOption.FILTER && DeviceText.isStorage(node.id)) tip("§7" + tr("storage.filter"));
        else if (option == DeviceOption.FUZZY) tip("§7" + tr("fuzzy.help"));
        else if (option == DeviceOption.LOCK) tip("§7" + tr("lock.help"));
        else if (option == DeviceOption.ISOLATE) tip("§7" + tr("isolated.help"));
        if (!menu.editable || !menu.enabled(option)) return;
        if (option == DeviceOption.PRIORITIES) tip("§7" + tr("priorities.help"));
        else if (option.choices == 0) tip("§7" + tr("edit"));
        if (option.choices > 2) tip("§7" + tr("cycle"));
    }

    static int priorityMode() {
        if (isCtrlKeyDown()) return 1;
        return Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU) ? 2 : 0;
    }

    private void drawResources() {
        for (int i = 0; i < node.filterSlots(); i++) {
            int x = layout.filterX(i);
            RSKey key = node.filters[i];
            long amount = node.amounts[i];
            if (key != null) resource(key, x, 20, menu.numbered() ? compact(amount) : null);
            boolean enabled = DeviceOption.canFilter(node);
            int result = menu.details.getByte("result" + i);
            if (result > 0) indicator(x, 20, result == 3 ? 0xFF48D6F1 : 0xFFED4A30);
            if (over(x - 1, 19, 18, 18)) {
                drawRect(x, 20, x + 16, 36, 0x45FFFFFF);
                tip(key == null ? tr("filter") : key.name());
                if (key != null && menu.numbered()) tip("§b" + amountLabel(key, amount));
                if (result > 0) tip((result == 3 ? "§b" : "§c") + tr("result." + result));
                if (!enabled) tip("§7" + tr("relay.disabled"));
                else if (!menu.editable) tip("§c" + tr("readOnly"));
                else {
                    tip("§7" + tr("filter.set"));
                    if (key != null) tip("§7" + tr(menu.numbered() ? "filter.edit" : "filter.clear"));
                }
            }
            if (!enabled) drawRect(x, 20, x + 16, 36, 0x90808080);
        }
        if (layout != DeviceLayout.INTERFACE) return;
        for (int i = 0; i < menu.tanks.length; i++) {
            if (menu.tanks[i] == null || node.getStackInSlot(i) != null) continue;
            resource(menu.tanks[i], layout.slotX(i), layout.slotY(i), compact(menu.levels[i]));
        }
    }

    private String amountLabel(RSKey key, long amount) {
        return tr(key.isFluid() ? "amount.fluid" : "amount.item", number(amount));
    }

    void indicator(int x, int y, int color) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        drawRect(x + 11, y, x + 16, y + 5, 0xFF373737);
        drawRect(x + 12, y, x + 16, y + 4, color);
        GL11.glPopAttrib();
    }

    private void drawSlotHints() {
        Slot slot = hoveredSlot(mouseX, mouseY);
        if (slot == null || slot.inventory != node || slot.getHasStack()) return;
        int i = slot.getSlotIndex();
        if (i >= node.slots()) {
            tip(tr("upgrade"));
            return;
        }
        switch (node.id) {
            case "security_manager" -> tip(tr(i == 18 ? "fallback" : "card"));
            case "autocrafter" -> tip(tr("pattern"));
            case "disk_drive" -> tip(tr("disk"));
            case "disk_interface" -> tip(tr(i < 3 ? "disk.in" : "disk.out"));
            case "network_transmitter" -> tip(tr("link.card"));
            case "interface" -> {
                if (menu.tanks[i] != null) {
                    tip(menu.tanks[i].name());
                    tip("§b" + amountLabel(menu.tanks[i], menu.levels[i]));
                }
                tip(tr(i < 9 ? "output" : "input"));
                tip("§7" + tr("tank"));
            }
            default -> {}
        }
    }

    private void resource(RSKey key, int x, int y, String count) {
        if (key.isFluid()) {
            FluidStack fluid = key.fluid(1000);
            if (fluid == null) return;
            IIcon icon = fluid.getFluid()
                .getIcon(fluid);
            int color = fluid.getFluid()
                .getColor(fluid);
            if (icon == null) drawRect(x, y, x + 16, y + 16, color | 0xFF000000);
            else {
                bind(TextureMap.locationBlocksTexture);
                GL11.glColor4f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
                drawTexturedModelRectFromIcon(x, y, icon, 16, 16);
                GL11.glColor4f(1, 1, 1, 1);
            }
        } else {
            renderStack(key.item(1), x, y);
        }
        if (count != null) {
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glPushMatrix();
            GL11.glTranslatef(x + 17, y + 11, 0);
            GL11.glScalef(0.65f, 0.65f, 1);
            fontRendererObj.drawStringWithShadow(count, -fontRendererObj.getStringWidth(count), 0, 0xFFFFFF);
            GL11.glPopMatrix();
            GL11.glEnable(GL11.GL_DEPTH_TEST);
        }
    }

    void renderStack(ItemStack stack, int x, int y) {
        if (stack == null) return;
        RenderHelper.enableGUIStandardItemLighting();
        itemRender.renderItemAndEffectIntoGUI(fontRendererObj, mc.getTextureManager(), stack, x, y);
        RenderHelper.disableStandardItemLighting();
        GL11.glColor4f(1, 1, 1, 1);
    }

    void sprite(int index, int x, int y) {
        bind(CONTROLS);
        drawTexturedModalRect(x, y, index % 12 * 18, index / 12 * 18, 18, 18);
    }

    void bind(ResourceLocation texture) {
        GL11.glColor4f(1, 1, 1, 1);
        mc.getTextureManager()
            .bindTexture(texture);
    }

    void text(String label, int x, int y, int maxWidth, int color) {
        String visible = label;
        if (fontRendererObj.getStringWidth(label) > maxWidth) {
            visible = fontRendererObj.trimStringToWidth(label, maxWidth - 8) + "..";
            if (over(LEFT + x, y, maxWidth, 9)) tip(label);
        }
        fontRendererObj.drawString(visible, LEFT + x, y, color);
    }

    void tip(String line) {
        if (!line.isEmpty())
            tooltip.addAll(fontRendererObj.listFormattedStringToWidth(line, Math.min(205, width - 36)));
    }

    boolean over(int x, int y, int w, int h) {
        return editor == null && hit(mouseX, mouseY, x, y, w, h);
    }

    static boolean hit(int x, int y, int left, int top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }

    private Slot hoveredSlot(int x, int y) {
        for (Object entry : menu.inventorySlots) {
            Slot slot = (Slot) entry;
            if (hit(x, y, slot.xDisplayPosition - 1, slot.yDisplayPosition - 1, 18, 18)) return slot;
        }
        return null;
    }

    private int filterAt(int x, int y) {
        for (int i = 0; i < node.filterSlots(); i++) {
            if (hit(x, y, layout.filterX(i) - 1, 19, 18, 18)) return i;
        }
        return -1;
    }

    /** Absolute coordinates, shared with the optional NEI handlers. */
    public RSKey keyAt(int x, int y) {
        if (editor != null) return null;
        int filter = filterAt(x - guiLeft, y - guiTop);
        if (filter >= 0) return node.filters[filter];
        if (layout == DeviceLayout.INTERFACE) {
            Slot slot = hoveredSlot(x - guiLeft, y - guiTop);
            if (slot != null && slot.inventory == node && slot.getSlotIndex() < menu.tanks.length) {
                return menu.tanks[slot.getSlotIndex()];
            }
        }
        return null;
    }

    public boolean drop(int x, int y, RSKey key, long amount) {
        if (editor != null || key == null || !menu.editable || !DeviceOption.canFilter(node)) return false;
        int filter = filterAt(x - guiLeft, y - guiTop);
        if (filter < 0) return false;
        NBTTagCompound payload = filterPayload(filter);
        payload.setTag("key", key.write());
        payload.setLong("amount", Math.max(1, amount));
        menu.send("drag", payload);
        return true;
    }

    private static NBTTagCompound slotPayload(int slot) {
        NBTTagCompound payload = new NBTTagCompound();
        payload.setInteger("slot", slot);
        return payload;
    }

    private NBTTagCompound filterPayload(int slot) {
        NBTTagCompound payload = slotPayload(slot);
        if (node.filters[slot] != null) payload.setTag("previous", node.filters[slot].write());
        return payload;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) {
        if (editor != null) {
            consumed = true;
            if (editor.click(mc, x, y, button)) editor = null;
            return;
        }
        consumed = interact(x - guiLeft, y - guiTop, button);
        if (!consumed) super.mouseClicked(x, y, button);
    }

    private boolean interact(int x, int y, int button) {
        if (button > 1) return false;
        for (int i = 0; i < menu.options.size(); i++) {
            if (!hit(x, y, optionX(i), optionY(i), 18, 18)) continue;
            DeviceOption option = menu.options.get(i);
            if (!menu.editable || !menu.enabled(option)) return true;
            if (option.choices == 0 || (option == DeviceOption.VOID && option.value(node) == 0)) {
                openEditor(i, -1);
            } else {
                NBTTagCompound payload = new NBTTagCompound();
                payload.setInteger("index", i);
                payload.setBoolean("reverse", button == 1);
                menu.send("option", payload);
            }
            return true;
        }
        if (panel.click(x, y, button)) return true;
        int filter = filterAt(x, y);
        if (filter >= 0) {
            if (!menu.editable || !DeviceOption.canFilter(node)) return true;
            NBTTagCompound payload = filterPayload(filter);
            if (contextStack() != null) {
                payload.setBoolean("fluid", button == 1);
                menu.send("filter", payload);
            } else if (node.filters[filter] != null && button == 0 && menu.numbered()) {
                openEditor(-1, filter);
            } else if (node.filters[filter] != null) {
                menu.send("clear", payload);
            }
            return true;
        }
        Slot slot = hoveredSlot(x, y);
        if (slot == null) return false;
        if (slot.inventory == node && layout == DeviceLayout.INTERFACE
            && slot.getSlotIndex() < menu.tanks.length
            && !slot.getHasStack()
            && contextStack() != null
            && (menu.tanks[slot.getSlotIndex()] != null
                || (button == 1 && RSFluids.contained(contextStack()) != null))) {
            if (menu.editable) menu.send("tank", slotPayload(slot.getSlotIndex()));
            return true;
        }
        if (isShiftKeyDown() && slot.inventory == menu.context.player.inventory
            && slot.getHasStack()
            && contextStack() == null
            && menu.editable
            && DeviceOption.canFilter(node)) {
            return quickFilter(slot, button == 1);
        }
        return false;
    }

    private boolean quickFilter(Slot source, boolean fluid) {
        if (node.filterSlots() == 0 || node.is("interface")) return false;
        for (int i = 0; i < node.getSizeInventory(); i++) {
            if (menu.getSlot(i)
                .isItemValid(source.getStack())) return false;
        }
        fluid = menu.fluidFilter(fluid);
        RSKey key = fluid ? RSKey.of(RSFluids.contained(source.getStack())) : RSKey.of(source.getStack());
        if (key == null) return false;
        int empty = -1;
        for (int i = 0; i < node.filterSlots(); i++) {
            if (key.equals(node.filters[i])) return true;
            if (empty < 0 && node.filters[i] == null) empty = i;
        }
        if (empty < 0) return false;
        NBTTagCompound payload = slotPayload(empty);
        payload.setInteger("playerSlot", source.getSlotIndex());
        payload.setBoolean("fluid", fluid);
        menu.send("quick", payload);
        return true;
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long duration) {
        if (!consumed && editor == null) super.mouseClickMove(x, y, button, duration);
    }

    @Override
    protected void mouseMovedOrUp(int x, int y, int button) {
        if (!consumed && editor == null) super.mouseMovedOrUp(x, y, button);
        if (button >= 0) consumed = false;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int delta = Integer.signum(Mouse.getEventDWheel());
        if (delta == 0) return;
        if (editor != null) {
            editor.step(delta);
            return;
        }
        int x = Mouse.getEventX() * width / mc.displayWidth - guiLeft;
        int y = height - Mouse.getEventY() * height / mc.displayHeight - 1 - guiTop;
        if (layout == DeviceLayout.CONTROLLER) panel.scroll(x, y, delta);
        int slot = filterAt(x, y);
        if (slot < 0 || !menu.editable || !menu.numbered() || node.filters[slot] == null) return;
        NBTTagCompound payload = slotPayload(slot);
        payload.setTag("key", node.filters[slot].write());
        payload.setInteger("step", DeviceEditor.stepSize(delta));
        menu.send("adjust", payload);
    }

    private void openEditor(int option, int slot) {
        editor = new DeviceEditor(menu, fontRendererObj, option, slot);
        editor.position(width, height);
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (editor != null) editor.tick();
    }

    @Override
    protected void keyTyped(char character, int code) {
        if (editor == null) super.keyTyped(character, code);
        else if (editor.key(character, code)) editor = null;
    }
}
