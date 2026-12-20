/* SPDX-License-Identifier: MIT */
package li.cil.oc2.media;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;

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

/** No client requests or disk data are accepted. The remote view is scoped to one network connection. */
public final class MediaSync {

    private static final String CHANNEL = "oc2:media";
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
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        List<Descriptor> entries = MediaImages.localImages();
        try {
            for (int offset = 0; offset < Math.max(1, entries.size()); offset += MediaCatalog.PAGE_SIZE) {
                byte[] page = MediaCatalog.encode(entries, offset);
                channel
                    .sendTo(new FMLProxyPacket(Unpooled.wrappedBuffer(page), CHANNEL), (EntityPlayerMP) event.player);
            }
        } catch (IOException e) {
            MediaImages.LOG.warn("Failed to encode OC2 media descriptions", e);
        }
    }

    @SubscribeEvent
    public synchronized void connected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        connection = event.isLocal ? null : event.manager;
        catalog = new MediaCatalog();
        MediaImages.setRemote(null);
    }

    @SubscribeEvent
    public synchronized void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        if (connection != event.manager) return;
        connection = null;
        catalog = null;
        MediaImages.setRemote(null);
    }

    @SubscribeEvent
    public synchronized void receive(FMLNetworkEvent.ClientCustomPacketEvent event) {
        if (connection == null || connection != event.manager || catalog == null) return;
        ByteBuf buffer = event.packet.payload();
        if (buffer.readableBytes() > MediaCatalog.MAX_BYTES) {
            catalog = null;
            return;
        }
        byte[] page = new byte[buffer.readableBytes()];
        buffer.readBytes(page);
        try {
            Map<String, Descriptor> complete = catalog.decode(page);
            if (complete != null) {
                MediaImages.setRemote(complete);
                catalog = null;
            }
        } catch (IOException e) {
            catalog = null;
            MediaImages.LOG.warn("Invalid OC2 server media descriptions", e);
        }
    }
}
