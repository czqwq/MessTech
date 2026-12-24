/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.terminal.Terminal;

/** OC2's independent control channel and shared main-thread dispatch for peripheral channels. */
public final class Packets {

    public enum Action {
        START,
        SHUTDOWN,
        REBOOT,
        STOP
    }

    private static final DispatchQueue SERVER = new DispatchQueue(1024, 64);
    private static final DispatchQueue CLIENT = new DispatchQueue(512, 512);
    private static SimpleNetworkWrapper channel;
    private static long tick;

    private Packets() {}

    public static synchronized void initialize() {
        if (channel != null) return;
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("oc2:main");
        channel.registerMessage(Command.Handler.class, Command.class, 0, Side.SERVER);
        channel.registerMessage(Update.Handler.class, Update.class, 1, Side.CLIENT);
        FMLCommonHandler.instance()
            .bus()
            .register(new Packets());
    }

    public static void shutdown() {
        SERVER.clear();
        Displays.clear();
        tick = 0;
    }

    public static boolean queueServer(EntityPlayerMP player, Runnable task) {
        if (player == null || task == null) return false;
        NetHandlerPlayServer sender = player.playerNetServerHandler;
        return sender != null && SERVER
            .offer(player, () -> { if (player.playerNetServerHandler == sender && online(player)) task.run(); });
    }

    public static boolean queueServer(Runnable task) {
        return SERVER.offer(null, task);
    }

    public static boolean queueClient(Runnable task) {
        return CLIENT.offer(null, task);
    }

    public static boolean queue(MessageContext context, Runnable task) {
        if (context.side.isServer()) return queueServer(context.getServerHandler().playerEntity, task);
        return queueClient(() -> { if (ClientDisplays.current(context.netHandler)) task.run(); });
    }

    public static void output(MachineHost host, byte[] bytes) {
        Displays.output(host, bytes);
    }

    public static void output(DeviceTile terminal, byte[] bytes) {
        Displays.output(terminal, bytes);
    }

    public static void refresh(MachineHost host) {
        Displays.refresh(host);
    }

    public static void refresh(DeviceTile terminal) {
        Displays.refresh(terminal);
    }

    @SideOnly(Side.CLIENT)
    public static Terminal screen(DeviceTile tile) {
        return ClientDisplays.screen(tile);
    }

    static long tick() {
        return tick;
    }

    static boolean online(EntityPlayerMP player) {
        NetHandlerPlayServer handler = player.playerNetServerHandler;
        return handler != null && handler.playerEntity == player
            && handler.netManager.isChannelOpen()
            && !player.isDead
            && player.worldObj != null;
    }

    static void send(EntityPlayerMP player, Update update) {
        channel.sendTo(update, player);
    }

    static void send(Command command) {
        channel.sendToServer(command);
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP player)) return;
        Update settings = new Update(Update.SETTINGS, 0, 0, 0);
        settings.linux = MediaImages.available("hdd/sedna");
        settings.settings = DisplayConfig.current();
        send(player, settings);
        Update costs = new Update(Update.COSTS, 0, 0, 0);
        costs.costs = DisplayConfig.Costs.current();
        send(player, costs);
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP player) Displays.remove(player);
    }

    @SubscribeEvent
    public void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player instanceof EntityPlayerMP player) Displays.remove(player);
    }

    @SubscribeEvent
    @SideOnly(Side.CLIENT)
    public void connected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        CLIENT.connected(event.manager, ClientDisplays::reset);
    }

    @SubscribeEvent
    @SideOnly(Side.CLIENT)
    public void disconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        CLIENT.disconnected(event.manager, ClientDisplays::reset);
    }

    @SubscribeEvent
    public void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            tick++;
            SERVER.drain();
        } else {
            Displays.flush();
        }
    }

    @SubscribeEvent
    @SideOnly(Side.CLIENT)
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            CLIENT.drain();
            ClientDisplays.tick();
        }
    }
}
