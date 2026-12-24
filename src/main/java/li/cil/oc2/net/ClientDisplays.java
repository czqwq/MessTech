/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.INetHandler;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.recipe.Recipes;
import li.cil.oc2.terminal.Terminal;

/** GUI state is separate from the screen rendered in the world, so scrolling never moves another viewer's viewport. */
@SideOnly(Side.CLIENT)
final class ClientDisplays {

    private static final Map<DeviceTile, Screen> SCREENS = new WeakHashMap<>();
    private static final Terminal BLANK = new Terminal();
    private static long tick;

    private ClientDisplays() {}

    static boolean current(INetHandler handler) {
        Minecraft client = Minecraft.getMinecraft();
        return handler != null && client.getNetHandler() == handler
            && client.getNetHandler()
                .getNetworkManager()
                .isChannelOpen();
    }

    static void reset() {
        SCREENS.clear();
        DisplayConfig.apply(null);
        Recipes.setClientLinuxAvailable(false);
    }

    static void tick() {
        tick++;
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player != null && player.openContainer instanceof Session session) session.poll(tick);
        if (tick % 20 == 0) {
            SCREENS.entrySet()
                .removeIf(
                    entry -> player == null || tick - entry.getValue().lastSeen > 80
                        || entry.getValue()
                            .expired(tick)
                        || !Session.nearby(player, entry.getKey()));
        }
    }

    static Terminal screen(DeviceTile tile) {
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null || !Session.nearby(player, tile)) return BLANK;
        Screen screen = SCREENS.computeIfAbsent(tile, unused -> new Screen());
        screen.lastSeen = tick;
        if (tick >= screen.nextRequest) {
            Command request = new Command(Command.WATCH, player.dimension, 0, screen.requestToken());
            request.a = tile.xCoord;
            request.b = tile.yCoord;
            request.c = tile.zCoord;
            Packets.send(request);
            screen.nextRequest = tick + (screen.decoder.synchronizedScreen() ? 40 : 20);
        }
        return screen.terminal;
    }

    static void receive(Update message) {
        if (message.kind == Update.COSTS) {
            DisplayConfig.applyCosts(message.costs);
            return;
        }
        if (message.kind == Update.SETTINGS) {
            DisplayConfig.apply(message.settings);
            Recipes.setClientLinuxAvailable(message.linux);
            return;
        }
        EntityPlayer player = Minecraft.getMinecraft().thePlayer;
        if (player == null || message.dimension != player.dimension) return;
        if (message.window != 0) {
            if (player.openContainer instanceof Session session) session.receive(message);
            return;
        }
        World world = player.worldObj;
        if (world.blockExists(message.x, message.y, message.z)
            && world.getTileEntity(message.x, message.y, message.z) instanceof DeviceTile tile) {
            Screen screen = SCREENS.get(tile);
            if (screen != null) screen.receive(message, tick);
        }
    }

    static final class Screen {

        private final Terminal terminal = new Terminal();
        private final ScreenDecoder decoder = new ScreenDecoder();
        private long token;
        private long lastSeen;
        private long lastUpdate = tick;
        private long nextRequest;

        long requestToken() {
            // A retry can overtake a delayed reply. Keep the same subscription until an actual gap is observed.
            if (token == 0) token = ThreadLocalRandom.current()
                .nextLong() | 1L;
            return token;
        }

        boolean expired(long now) {
            return decoder.synchronizedScreen() && now - lastUpdate > 100;
        }

        void receive(Update frame, long now) {
            if (token == 0 || token != frame.token) return;
            lastUpdate = now;
            decoder.accept(terminal, frame);
            if (!decoder.synchronizedScreen()) {
                token = 0;
                terminal.reset();
                nextRequest = now;
            }
        }
    }
}
