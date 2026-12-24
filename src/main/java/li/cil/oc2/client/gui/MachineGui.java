/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.gui.MachineContainer;
import li.cil.oc2.net.Packets;

/** Common OC2 toolbar. The small-screen layout puts it below the terminal to retain all 80 columns. */
@SideOnly(Side.CLIENT)
public abstract class MachineGui extends GuiContainer {

    private static final int POWER = 0;
    private static final int CAPTURE = 1;
    private static final int SWITCH = 2;
    private static final int SETTINGS = 3;
    private static final int ENERGY = 4;
    private static final int[] INVENTORY_TOOLS = { POWER, SWITCH };
    private static final int[] TERMINAL_TOOLS = { POWER, CAPTURE, SWITCH };
    private static final int[] SERIAL_TOOLS = { CAPTURE, SETTINGS };
    private static boolean captureInput;

    final MachineContainer session;
    final boolean remote;
    final boolean inventory;
    private final int[] tools;
    private int pressedTool = -1;
    private long releaseAt;
    boolean horizontal;

    MachineGui(MachineContainer session) {
        super(session);
        this.session = session;
        remote = session.mode() == MachineContainer.REMOTE_TERMINAL;
        inventory = session.mode() == MachineContainer.COMPUTER_INVENTORY
            || session.mode() == MachineContainer.ROBOT_INVENTORY;
        tools = remote ? SERIAL_TOOLS : inventory ? INVENTORY_TOOLS : TERMINAL_TOOLS;
    }

    public static void initialize() {
        MinecraftForge.EVENT_BUS.register(new KeyboardOverlay());
    }

    /** Let the player see the projection without changing a global HUD preference or unbinding hotbar keys. */
    public static final class KeyboardOverlay {

        @SubscribeEvent
        public void beforeOverlay(RenderGameOverlayEvent.Pre event) {
            if (event.type == RenderGameOverlayEvent.ElementType.HOTBAR
                && Minecraft.getMinecraft().currentScreen instanceof KeyboardScreen) {
                event.setCanceled(true);
            }
        }
    }

    public static GuiScreen open(int id, EntityPlayer player, World world, int x, int y, int z) {
        MachineContainer session = MachineContainer.open(id, player, world, x, y, z);
        if (session == null) return unavailable();
        return switch (id) {
            case MachineContainer.COMPUTER_INVENTORY, MachineContainer.ROBOT_INVENTORY -> new HardwareScreen(session);
            case MachineContainer.KEYBOARD -> new KeyboardScreen(session);
            default -> new TerminalScreen(session, id == MachineContainer.REMOTE_TERMINAL_SETTINGS);
        };
    }

    /**
     * FML assigns the server window ID to player.openContainer after it displays the screen. If a
     * robot or tile vanished between the two opens, returning null would redirect the machine's
     * slot updates to the player's inventory. Keep an empty window until the ID is known.
     */
    public static GuiScreen unavailable() {
        return new GuiScreen() {

            private final UnavailableWindow discardedWindow = new UnavailableWindow();

            @Override
            public void initGui() {
                mc.thePlayer.openContainer = discardedWindow;
            }

            @Override
            public void updateScreen() {
                if (mc.thePlayer != null && mc.currentScreen == this
                    && discardedWindow.mayClose(mc.thePlayer.openContainer)) {
                    mc.thePlayer.closeScreen();
                }
            }

            @Override
            protected void keyTyped(char character, int code) {}

            @Override
            public boolean doesGuiPauseGame() {
                return false;
            }
        };
    }

    static boolean inside(int x, int y, int left, int top, int w, int h) {
        return x >= left && y >= top && x < left + w && y < top + h;
    }

    static String text(String key, Object... args) {
        return I18n.format(key, args);
    }

    String status() {
        if (!session.ready()) return text("gui.oc2.machine.connecting");
        if (remote) {
            return text(
                "gui.oc2.terminal." + (session.connected() ? "connected" : "disconnected"),
                session.address(),
                session.baudRate());
        }
        if (!session.error()
            .isEmpty()) return text(session.error());
        if (session.starting()) return text("gui.oc2.machine.starting");
        return text("gui.oc2.machine." + (session.running() ? "running" : "off"));
    }

    int statusColor() {
        if (!session.ready()) return 0x9B9B9B;
        if (remote) return session.connected() ? 0x8AC1E9 : 0xFFB63F;
        if (!session.error()
            .isEmpty()) return 0xFFB63F;
        return session.powered() ? 0x8AC1E9 : 0xB0B0B0;
    }

    void tip(int x, int y, String... lines) {
        List<String> wrapped = new ArrayList<>();
        int maxWidth = Math.min(205, Math.max(x, width - x) - 25);
        for (String line : lines) {
            if (!line.isEmpty())
                wrapped.addAll(fontRendererObj.listFormattedStringToWidth(line, Math.max(50, maxWidth)));
        }
        if (!wrapped.isEmpty()) drawHoveringText(wrapped, x, Math.max(y, 17), fontRendererObj);
    }

    boolean capture() {
        return captureInput;
    }

    private int barX() {
        return horizontal ? (width - tools.length * 14 - 6 - (hasEnergy() ? 32 : 0)) / 2 : guiLeft;
    }

    private int barY() {
        return horizontal ? guiTop + ySize - 19 : guiTop + 8;
    }

    private boolean hasEnergy() {
        return !remote && session.capacity() > 0;
    }

    private int hoveredTool(int x, int y) {
        int across = horizontal ? y - barY() : x - barX();
        int along = horizontal ? x - barX() : y - barY();
        if (across < 0 || across >= 19 || along < 0) return -1;
        if (along >= 3 && along < 3 + tools.length * 14) return tools[(along - 3) / 14];
        if (hasEnergy() && along >= 6 + tools.length * 14 && along < 38 + tools.length * 14) return ENERGY;
        return -1;
    }

    void drawToolbar(int mouseX, int mouseY) {
        int x = barX(), y = barY();
        int length = tools.length * 14 + 6;
        int hover = hoveredTool(mouseX, mouseY);
        GuiSprite.TOOLBAR.frame(x, y, horizontal ? length : 19, horizontal ? 19 : length, 3);
        for (int i = 0; i < tools.length; i++) {
            int tool = tools[i];
            int left = x + 4 + (horizontal ? 14 * i : 0);
            int top = y + 4 + (horizontal ? 0 : 14 * i);
            boolean hot = hover == tool && session.ready();
            boolean pressed = pressedTool == tool && Minecraft.getSystemTime() < releaseAt;
            if (hot) drawRect(left - 1, top - 1, left + 13, top + 13, 0xFF476275);
            switch (tool) {
                case POWER -> GuiSprite.POWER.toggle(left, top, pressed, session.ready() && session.powered());
                case CAPTURE -> GuiSprite.INPUT.toggle(left, top, pressed, capture());
                case SWITCH -> GuiSprite.INVENTORY.region(left, top, hot || inventory ? 15 : 1, 1, 12, 12);
                case SETTINGS -> GuiSprite.CONFIG.region(left, top, hot ? 15 : 1, 1, 12, 12);
            }
        }
        if (!hasEnergy()) return;
        x += horizontal ? length : 0;
        y += horizontal ? 0 : length;
        GuiSprite.TOOLBAR.frame(x, y, horizontal ? 32 : 19, horizontal ? 19 : 32, 3);
        GuiSprite.INSET.frame(x + 3, y + 3, horizontal ? 26 : 13, horizontal ? 13 : 26, 3);
        int fill = (int) Math.min(24, Math.max(0, 24L * session.energy() / session.capacity()));
        for (int i = 0; i < fill; i += 16) {
            int span = Math.min(16, fill - i);
            if (horizontal) GuiSprite.ENERGY.region(x + 4 + i, y + 4, 0, 0, span, 11);
            else GuiSprite.ENERGY.region(x + 4, y + 28 - i - span, 0, 0, 11, span);
        }
    }

    boolean toolbarTip(int x, int y) {
        int tool = hoveredTool(x, y);
        if (tool == -1) return false;
        if (!session.ready()) {
            tip(x, y, status());
            return true;
        }
        switch (tool) {
            case POWER -> {
                if (!session.powered()) tip(x, y, text("gui.oc2.computer.power.on"));
                else tip(
                    x,
                    y,
                    powerTip(Packets.Action.SHUTDOWN, "shutdown"),
                    powerTip(Packets.Action.REBOOT, "reboot"),
                    powerTip(Packets.Action.STOP, "power_off"));
            }
            case CAPTURE -> tip(
                x,
                y,
                text("gui.oc2.computer.capture_input.capt"),
                "§7" + text("gui.oc2.computer.capture_input.desc"));
            case SWITCH -> tip(
                x,
                y,
                text(inventory ? "gui.oc2.machine.open_terminal.capt" : "gui.oc2.machine.open_inventory.capt"));
            case SETTINGS -> tip(x, y, text("gui.oc2.open_configuration.capt"), "§7" + status());
            case ENERGY -> tip(
                x,
                y,
                text("tooltip.oc2.energy", session.energy() + " / " + session.capacity()),
                "§7" + text("tooltip.oc2.energyConsumption", session.consumption()));
        }
        return true;
    }

    private String powerTip(Packets.Action action, String key) {
        return (action == powerAction() ? "§f" : "§7") + text("gui.oc2.computer.power." + key);
    }

    private Packets.Action powerAction() {
        if (!session.powered()) return Packets.Action.START;
        if (isCtrlKeyDown()) return Packets.Action.STOP;
        return isShiftKeyDown() ? Packets.Action.REBOOT : Packets.Action.SHUTDOWN;
    }

    boolean clickToolbar(int x, int y, int button) {
        int tool = hoveredTool(x, y);
        if (tool == -1) return false;
        if (tool == ENERGY || button != 0 || !session.ready() || mc.thePlayer.inventory.getItemStack() != null)
            return true;
        pressedTool = tool;
        releaseAt = Minecraft.getSystemTime() + 200;
        mc.thePlayer.playSound("gui.button.press", 0.6F, 1);
        switch (tool) {
            case POWER -> session.power(powerAction());
            case CAPTURE -> captureInput = !captureInput;
            case SWITCH -> session.toggleGui();
            case SETTINGS -> openSettings();
        }
        return true;
    }

    void openSettings() {}
}
