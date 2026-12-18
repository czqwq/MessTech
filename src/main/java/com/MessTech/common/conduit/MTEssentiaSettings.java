package com.MessTech.common.conduit;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

import com.MessTech.common.network.MTNetwork;
import com.enderio.core.client.gui.button.CheckBox;
import com.enderio.core.client.gui.button.ColorButton;
import com.enderio.core.client.gui.button.IconButton;
import com.enderio.core.client.gui.widget.GuiToolTip;
import com.enderio.core.common.util.DyeColor;
import com.gtnewhorizons.aspectrecipeindex.common.items.ItemAspect;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.conduit.ConnectionMode;
import crazypants.enderio.conduit.gui.BaseSettingsPanel;
import crazypants.enderio.conduit.gui.GuiExternalConnection;
import crazypants.enderio.gui.IconEIO;
import crazypants.enderio.gui.RedstoneModeButton;
import crazypants.enderio.machine.IRedstoneModeControlable;
import crazypants.enderio.machine.RedstoneControlMode;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IEssentiaContainerItem;
import thaumcraft.client.lib.UtilsFX;

/** Native Ender IO layout, controls and ghost-filter slots; NEI supplies the aspect markers. */
@SideOnly(Side.CLIENT)
public class MTEssentiaSettings extends BaseSettingsPanel {

    private static final int WHITE_OUTPUT = GuiExternalConnection.nextButtonId();
    private static final int WHITE_INPUT = GuiExternalConnection.nextButtonId();
    private static final int REDSTONE = GuiExternalConnection.nextButtonId();
    private static final int SIGNAL = GuiExternalConnection.nextButtonId();
    private static final int OUTPUT_COLOR = GuiExternalConnection.nextButtonId();
    private static final int INPUT_COLOR = GuiExternalConnection.nextButtonId();
    private static final int FILTER_Y = 63;
    private static final int FILTER_COLUMNS = 5;
    private final IconButton outputList;
    private final IconButton inputList;
    private final RedstoneModeButton redstone;
    private final ColorButton signal;
    private final ColorButton outputColor;
    private final ColorButton inputColor;
    private final List<GuiToolTip> tooltips = new ArrayList<>();

    public MTEssentiaSettings(GuiExternalConnection gui, MTEnderEssentiaConduit conduit) {
        super(
            IconEIO.WRENCH_OVERLAY_FLUID,
            StatCollector.translateToLocal("item.messtech.enderEssentiaConduit.name"),
            gui,
            conduit,
            "in_out_settings");
        textureHeight += 48;
        outputList = new IconButton(gui, WHITE_OUTPUT, leftColumn, customTop, IconEIO.FILTER_WHITELIST);
        inputList = new IconButton(gui, WHITE_INPUT, rightColumn, customTop, IconEIO.FILTER_WHITELIST);
        outputColor = new ColorButton(gui, OUTPUT_COLOR, leftColumn + 21, customTop);
        inputColor = new ColorButton(gui, INPUT_COLOR, rightColumn + 21, customTop);
        outputColor.setToolTipHeading(text("outputChannel"));
        inputColor.setToolTipHeading(text("inputChannel"));
        int controlX = rightColumn + 21 + inputColor.getWidth();
        redstone = new RedstoneModeButton(gui, REDSTONE, controlX, customTop, new IRedstoneModeControlable() {

            @Override
            public RedstoneControlMode getRedstoneControlMode() {
                return settings().redstone;
            }

            @Override
            public void setRedstoneControlMode(RedstoneControlMode mode) {
                if (settings().redstone != mode) {
                    settings().redstone = mode;
                    send();
                }
            }
        });
        signal = new ColorButton(gui, SIGNAL, controlX + redstone.getWidth(), customTop);
        signal.setToolTipHeading(text("signalColor"));
    }

    private static String text(String key) {
        return StatCollector.translateToLocal("messtech.essentiaConduit.gui." + key);
    }

    private MTEnderEssentiaConduit conduit() {
        return (MTEnderEssentiaConduit) con;
    }

    private MTEssentiaPortSettings settings() {
        return conduit().port(gui.getDir());
    }

    private void send() {
        MTNetwork.NETWORK.sendToServer(new MTEssentiaConnectionPacket(conduit(), gui.getDir()));
    }

    @Override
    protected void initCustomOptions() {
        for (GuiToolTip tooltip : tooltips) gui.removeToolTip(tooltip);
        tooltips.clear();
        gui.getContainer()
            .setInventorySlotsVisible(true);
        outputList.onGuiInit();
        inputList.onGuiInit();
        outputColor.onGuiInit();
        inputColor.onGuiInit();
        redstone.onGuiInit();
        signal.onGuiInit();
        outputColor.setColorIndex(settings().outputColor.ordinal());
        inputColor.setColorIndex(settings().inputColor.ordinal());
        signal.setColorIndex(settings().signalColor.ordinal());
        for (int side = 0; side < 2; side++) {
            final boolean input = side == 1;
            for (int slot = 0; slot < MTEssentiaPortSettings.FILTER_SIZE; slot++) {
                final int index = slot;
                Rectangle bounds = new Rectangle(
                    4 + side * 100 + slot % FILTER_COLUMNS * 18,
                    FILTER_Y + slot / FILTER_COLUMNS * 18,
                    18,
                    18);
                GuiToolTip tooltip = new GuiToolTip(bounds, (String[]) null) {

                    @Override
                    public List<String> getToolTipText() {
                        Aspect aspect = (input ? settings().input : settings().output)[index];
                        return aspect == null ? Collections.singletonList(text("drag"))
                            : Collections.singletonList(aspect.getName());
                    }
                };
                tooltips.add(tooltip);
                gui.addToolTip(tooltip);
            }
        }
    }

    @Override
    public void deactivate() {
        super.deactivate();
        outputList.detach();
        inputList.detach();
        outputColor.detach();
        inputColor.detach();
        redstone.detach();
        signal.detach();
        for (GuiToolTip tooltip : tooltips) gui.removeToolTip(tooltip);
        tooltips.clear();
    }

    @Override
    protected void updateFilterButtons() {
        updateList(outputList, settings().outputBlacklist);
        updateList(inputList, settings().inputBlacklist);
    }

    private void updateList(IconButton button, boolean blacklist) {
        button.setIcon(blacklist ? IconEIO.FILTER_BLACKLIST : IconEIO.FILTER_WHITELIST);
        button.setToolTip(text(blacklist ? "blacklist" : "whitelist"));
    }

    @Override
    public void actionPerformed(GuiButton button) {
        if (button.id == 327 || button.id == 328) {
            ConnectionMode previous = con.getConnectionMode(gui.getDir());
            boolean input = previous.acceptsInput();
            boolean output = previous.acceptsOutput();
            if (button.id == 327) output = !output;
            else input = !input;
            ConnectionMode mode = input ? (output ? ConnectionMode.IN_OUT : ConnectionMode.INPUT)
                : (output ? ConnectionMode.OUTPUT : ConnectionMode.DISABLED);
            con.setConnectionMode(gui.getDir(), mode);
            connectionModeChanged(mode);
            if (button instanceof CheckBox) ((CheckBox) button).setSelected(button.id == 327 ? output : input);
        } else if (button.id == WHITE_OUTPUT) settings().outputBlacklist = !settings().outputBlacklist;
        else if (button.id == WHITE_INPUT) settings().inputBlacklist = !settings().inputBlacklist;
        else if (button.id == OUTPUT_COLOR) settings().outputColor = DyeColor.VALUES[outputColor.getColorIndex()];
        else if (button.id == INPUT_COLOR) settings().inputColor = DyeColor.VALUES[inputColor.getColorIndex()];
        else if (button.id == SIGNAL) settings().signalColor = DyeColor.VALUES[signal.getColorIndex()];
        else return;
        send();
    }

    @Override
    public void mouseClicked(int x, int y, int button) {
        if (button == 0 || button == 1) {
            ItemStack held = Minecraft.getMinecraft().thePlayer.inventory.getItemStack();
            setFilterFromItem(x, y, button == 1 ? null : held);
        }
    }

    /** Same ghost-slot semantics as EIO: accept a dragged copy, or clear with an empty cursor. */
    public boolean setFilterFromItem(int x, int y, ItemStack stack) {
        for (int side = 0; side < 2; side++) {
            int dx = x - 4 - side * 100;
            int dy = y - FILTER_Y;
            if (dx < 0 || dx >= FILTER_COLUMNS * 18 || dy < 0 || dy >= 36) continue;
            int slot = dy / 18 * FILTER_COLUMNS + dx / 18;
            if (slot >= MTEssentiaPortSettings.FILTER_SIZE) return false;
            Aspect aspect = aspectFromItem(stack);
            if (stack != null && aspect == null) return false;
            (side == 1 ? settings().input : settings().output)[slot] = aspect;
            send();
            return true;
        }
        return false;
    }

    private Aspect aspectFromItem(ItemStack stack) {
        if (stack == null) return null;
        if (Loader.isModLoaded("aspectrecipeindex")) {
            Aspect aspect = indexAspect(stack);
            if (aspect != null) return aspect;
        }
        if (stack.getItem() instanceof IEssentiaContainerItem) {
            AspectList list = ((IEssentiaContainerItem) stack.getItem()).getAspects(stack);
            if (list != null && list.size() == 1) return list.getAspects()[0];
        }
        return null;
    }

    @Optional.Method(modid = "aspectrecipeindex")
    private Aspect indexAspect(ItemStack stack) {
        return stack.getItem() instanceof ItemAspect ? ItemAspect.getAspect(stack) : null;
    }

    @Override
    protected void renderCustomOptions(int top, float partialTicks, int mouseX, int mouseY) {
        int x = gui.getGuiLeft();
        int y = gui.getGuiTop();
        String filter = text("filter");
        int labelWidth = gui.getFontRenderer()
            .getStringWidth(filter);
        gui.getFontRenderer()
            .drawString(filter, x + 49 - labelWidth / 2, y + 49, 0x404040);
        gui.getFontRenderer()
            .drawString(filter, x + 149 - labelWidth / 2, y + 49, 0x404040);
        for (int side = 0; side < 2; side++) {
            Aspect[] entries = side == 1 ? settings().input : settings().output;
            for (int slot = 0; slot < entries.length; slot++) {
                int sx = x + 4 + side * 100 + slot % FILTER_COLUMNS * 18;
                int sy = y + FILTER_Y + slot / FILTER_COLUMNS * 18;
                GL11.glColor4f(1, 1, 1, 1);
                gui.bindGuiTexture();
                gui.drawTexturedModalRect(sx, sy, 24, 238, 18, 18);
                if (entries[slot] != null) {
                    // TC enables lighting on exit; keep its render state local to the aspect icon.
                    GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
                    try {
                        UtilsFX.drawTag(sx + 1, sy + 1, entries[slot], 0, 0, 0);
                    } finally {
                        GL11.glPopAttrib();
                    }
                }
            }
        }
        GL11.glColor4f(1, 1, 1, 1);
        gui.getFontRenderer()
            .drawString(text("drag"), x + 8, y + 111, 0x404040);
        gui.getFontRenderer()
            .drawString(text("clear"), x + 8, y + 123, 0x404040);
    }
}
