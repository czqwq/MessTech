package com.MessTech.common.machine.steam;

import static com.MessTech.common.machine.steam.MTSteamGogglesHistory.HOURLY;
import static com.MessTech.common.machine.steam.MTSteamGogglesHistory.RECENT;
import static net.minecraft.util.StatCollector.translateToLocal;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.renderer.Tessellator;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Network packets enqueue samples. The Minecraft client thread owns the history and its drawing cache. */
@SideOnly(Side.CLIENT)
public final class MTSteamGogglesHud {

    private static final Queue<Consumer<MTSteamGogglesHistory>> INBOX = new ConcurrentLinkedQueue<>();
    private static final String KEY = "messtech.steam.goggles.";
    private static final int WIDTH = 224;
    private static final int HEIGHT = 106;
    private static final int LEFT = 67;
    private static final int RIGHT = WIDTH - 7;
    private static final int TOP = 23;
    private static final int BOTTOM = 57;
    private static final int LABEL = 0xC4D2DA;
    private static final int STEAM = 0x96E9F9;
    private static final int BRASS = 0xFFC884;
    private static final int DIVIDER = 0x704E7382;

    private final MTSteamGogglesHistory history = new MTSteamGogglesHistory();
    private final List<float[]> plot = new ArrayList<>();
    private final Change recent = new Change();
    private final Change hourly = new Change();
    private String storage;
    private String minimum;
    private String maximum;

    private MTSteamGogglesHud() {}

    public static void register() {
        MTSteamGogglesHud hud = new MTSteamGogglesHud();
        MinecraftForge.EVENT_BUS.register(hud);
        FMLCommonHandler.instance()
            .bus()
            .register(hud);
    }

    public static void receive(UUID network, BigInteger litres, long tick) {
        INBOX.add(history -> history.record(network, litres, tick));
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        // A disconnect may originate on Netty. Do not touch the renderer there.
        INBOX.clear();
        INBOX.add(MTSteamGogglesHistory::clear);
    }

    @SubscribeEvent
    public void onUnload(WorldEvent.Unload event) {
        if (event.world.isRemote && event.world == Minecraft.getMinecraft().theWorld) reset();
    }

    private void reset() {
        INBOX.clear();
        history.clear();
        plot.clear();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null || !MTSteamGoggles.isWorn(mc.thePlayer)) {
            if (history.size() != 0 || !INBOX.isEmpty()) reset();
            return;
        }
        if (INBOX.isEmpty()) return;
        Consumer<MTSteamGogglesHistory> update;
        while ((update = INBOX.poll()) != null) update.accept(history);
        plot.clear();
        if (history.size() == 0) return;

        storage = format(history.balance(), 28) + " L";
        minimum = format(history.minimum(), 7);
        maximum = format(history.maximum(), 7);
        recent.update(history, RECENT);
        hourly.update(history, HOURLY);
        history.plot((x, y) -> plot.add(new float[] { LEFT + (RIGHT - LEFT) * x, BOTTOM - (BOTTOM - TOP) * y }));
    }

    private static String format(BigInteger amount, int digits) {
        if (amount.abs()
            .toString()
            .length() <= digits) return String.format(Locale.ROOT, "%,d", amount);
        return String.format(Locale.ROOT, "%.3e", new BigDecimal(amount));
    }

    @SubscribeEvent
    public void onRender(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL || plot.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.gameSettings.hideGUI
            || mc.gameSettings.showDebugInfo
            || mc.currentScreen instanceof GuiChat) return;
        int width = event.resolution.getScaledWidth();
        int height = event.resolution.getScaledHeight();
        // GT's default power goggles use the lower left. Keep the crosshair and hotbar clear on small screens.
        float scale = Math.min(1f, Math.min((width - 22f) / (2 * WIDTH), (height - 65f) / HEIGHT));
        if (scale <= 0) return;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(width - 6 - WIDTH * scale, height - 52 - HEIGHT * scale, 0);
            GL11.glScalef(scale, scale, 1);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            drawPanel(mc.fontRenderer);
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private void drawPanel(FontRenderer font) {
        Gui.drawRect(0, 0, WIDTH, HEIGHT, 0xD4152029);
        Gui.drawRect(0, 0, WIDTH, 1, 0xFFCA935F);
        Gui.drawRect(0, 16, WIDTH, 17, DIVIDER);
        Gui.drawRect(0, 63, WIDTH, 64, DIVIDER);
        font.drawString(translateToLocal(KEY + "title"), 6, 5, BRASS);
        right(font, storage, 79, RIGHT, 5, STEAM);
        right(font, maximum, 4, LEFT - 6, TOP - 2, LABEL);
        right(font, minimum, 4, LEFT - 6, BOTTOM - 6, LABEL);
        right(font, translateToLocal(KEY + "recent"), 4, LEFT - 6, 36, BRASS);
        drawChart();
        font.drawString(translateToLocal(KEY + "period"), 6, 68, LABEL);
        right(font, translateToLocal(KEY + "delta"), 51, 125, 68, LABEL);
        right(font, translateToLocal(KEY + "rate"), 132, RIGHT, 68, LABEL);
        recent.render(font, KEY + "recent", 81);
        hourly.render(font, KEY + "hourly", 93);
    }

    private void drawChart() {
        for (int i = 0; i <= 2; i++) {
            int y = TOP + i * (BOTTOM - TOP) / 2;
            Gui.drawRect(LEFT, y, RIGHT, y + 1, DIVIDER);
        }
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glLineWidth(1f);
        GL11.glColor4f(1, 1, 1, 1);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawing(GL11.GL_LINE_STRIP);
        tessellator.setColorOpaque_I(STEAM);
        for (float[] point : plot) tessellator.addVertex(point[0], point[1], 0);
        tessellator.draw();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        int lastY = Math.round(plot.get(plot.size() - 1)[1]);
        Gui.drawRect(RIGHT - 1, lastY - 1, RIGHT + 2, lastY + 2, 0xFFFFC884);
    }

    private static void right(FontRenderer font, String text, int left, int right, int y, int color) {
        int width = font.getStringWidth(text);
        if (width <= right - left) {
            font.drawString(text, right - width, y, color);
            return;
        }
        float scale = (float) (right - left) / width;
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(left, y + 4 * (1 - scale), 0);
            GL11.glScalef(scale, scale, 1);
            font.drawString(text, 0, 0, color);
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static final class Change {

        private String delta;
        private String rate;
        private int color;

        private void update(MTSteamGogglesHistory history, long window) {
            BigInteger difference = history.delta(window);
            color = difference.signum() < 0 ? 0xFF9588 : difference.signum() > 0 ? 0x86F6C4 : LABEL;
            if (history.elapsed(window) == 0) {
                delta = rate = "-";
                return;
            }
            String sign = difference.signum() > 0 ? "+" : "";
            delta = sign + format(difference, 8) + " L";
            BigDecimal average = history.rate(window);
            rate = sign + (average.abs()
                .compareTo(BigDecimal.valueOf(100_000)) >= 0 ? format(average.toBigInteger(), 8)
                    : average.stripTrailingZeros()
                        .toPlainString())
                + " L/t";
        }

        private void render(FontRenderer font, String key, int y) {
            font.drawString(translateToLocal(key), 6, y, LABEL);
            right(font, delta, 51, 125, y, color);
            right(font, rate, 132, RIGHT, y, color);
        }
    }
}
