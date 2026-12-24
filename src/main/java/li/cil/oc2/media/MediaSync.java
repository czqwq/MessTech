/* SPDX-License-Identifier: MIT */
package li.cil.oc2.media;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.ContainerWorkbench;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.S2FPacketSetSlot;
import net.minecraft.server.MinecraftServer;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLEventChannel;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.internal.FMLProxyPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import li.cil.oc2.media.MediaImages.Descriptor;
import li.cil.oc2.recipe.Recipes;

/** No client requests or disk data are accepted. The remote view is scoped to one network connection. */
public final class MediaSync {

    private static final String CHANNEL = "oc2:media";
    private static MediaSync instance;
    private final FMLEventChannel channel = NetworkRegistry.INSTANCE.newEventDrivenChannel(CHANNEL);
    private NetworkManager connection;
    private MediaCatalog catalog;

    private MediaSync() {}

    public static void register() {
        MediaSync sync = new MediaSync();
        sync.channel.register(sync);
        FMLCommonHandler.instance()
            .bus()
            .register(sync);
        instance = sync;
    }

    /** Called by /oc2reload on its background worker. Neither a world nor a network connection is touched. */
    public static List<Descriptor> scan() throws IOException {
        return MediaImages.scan();
    }

    /** Install a complete catalog on the server thread and refresh all clients, including the local GUI. */
    public static int publish(List<Descriptor> scanned) {
        if (instance == null) throw new IllegalStateException("MediaSync is not registered");
        List<Descriptor> entries = new ArrayList<>(scanned);
        MediaImages.publish(entries);
        Recipes.setClientLinuxAvailable(MediaImages.describeLocal(MediaImages.LINUX) != null);
        instance.send(entries, null);
        MinecraftServer server = MinecraftServer.getServer();
        if (server != null && server.getConfigurationManager() != null) {
            for (Object online : server.getConfigurationManager().playerEntityList) {
                if (online instanceof EntityPlayerMP player) refreshWorkbench(player);
            }
        }
        return entries.size();
    }

    /** Server tick only. Do not infer the result layout of modded crafting menus. */
    private static void refreshWorkbench(EntityPlayerMP player) {
        Container menu = player.openContainer;
        if (menu == null) return;
        InventoryCrafting matrix;
        if (menu.getClass() == ContainerWorkbench.class) matrix = ((ContainerWorkbench) menu).craftMatrix;
        else if (menu.getClass() == ContainerPlayer.class) matrix = ((ContainerPlayer) menu).craftMatrix;
        else return;
        ItemStack previous = menu.getSlot(0)
            .getStack();
        if (!Recipes.staleMediaResult(matrix, previous)) return;
        menu.onCraftMatrixChanged(matrix);
        ItemStack result = menu.getSlot(0)
            .getStack();
        // EntityPlayerMP.sendSlotContents deliberately ignores SlotCrafting. The client cannot infer a
        // changed result by watching its input slots because none of them moved during the reload.
        if (!ItemStack.areItemStacksEqual(previous, result) && player.playerNetServerHandler != null) {
            player.playerNetServerHandler.sendPacket(new S2FPacketSetSlot(menu.windowId, 0, result));
        }
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP player) send(MediaImages.localImages(), player);
    }

    private void send(List<Descriptor> entries, EntityPlayerMP player) {
        try {
            for (int offset = 0; offset < Math.max(1, entries.size()); offset += MediaCatalog.PAGE_SIZE) {
                byte[] page = MediaCatalog.encode(entries, offset);
                FMLProxyPacket packet = new FMLProxyPacket(Unpooled.wrappedBuffer(page), CHANNEL);
                if (player == null) channel.sendToAll(packet);
                else channel.sendTo(packet, player);
            }
        } catch (IOException e) {
            MediaImages.LOG.warn("Failed to encode OC2 media descriptions", e);
        }
    }

    @SubscribeEvent
    public synchronized void connected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        connection = event.isLocal ? null : event.manager;
        catalog = event.isLocal ? null : new MediaCatalog();
        // Never show client-only templates while a remote server's pages are still arriving.
        Recipes.setClientLinuxAvailable(event.isLocal && MediaImages.describeLocal(MediaImages.LINUX) != null);
        MediaImages.setRemote(event.isLocal ? null : Collections.emptyMap());
    }

    @SubscribeEvent
    public synchronized void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        if (connection != event.manager) return;
        connection = null;
        catalog = null;
        Recipes.setClientLinuxAvailable(false);
        MediaImages.setRemote(null);
    }

    @SubscribeEvent
    public synchronized void receive(FMLNetworkEvent.ClientCustomPacketEvent event) {
        if (connection == null || connection != event.manager || catalog == null) return;
        ByteBuf buffer = event.packet.payload();
        if (buffer.readableBytes() > MediaCatalog.MAX_BYTES) {
            catalog = new MediaCatalog();
            return;
        }
        byte[] page = new byte[buffer.readableBytes()];
        buffer.readBytes(page);
        try {
            Map<String, Descriptor> complete = catalog.decode(page);
            if (complete != null) {
                Recipes.setClientLinuxAvailable(complete.containsKey(MediaImages.LINUX));
                MediaImages.setRemote(complete);
            }
        } catch (IOException e) {
            catalog = new MediaCatalog();
            MediaImages.LOG.warn("Invalid OC2 server media descriptions", e);
        }
    }
}
