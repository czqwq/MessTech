/* SPDX-License-Identifier: MIT */

package li.cil.oc2.filecard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import li.cil.oc2.filecard.TransferPacket.Op;
import li.cil.oc2.net.Session;

/** Server-thread transfer state. Only the RPC handler and the main-thread packet queue can change it. */
public final class Transfers {

    private static final int MAX_PENDING = 64;
    private static final long COOLDOWN = TimeUnit.SECONDS.toNanos(2);
    private static final Map<FileCard, Long> CARDS = new HashMap<>();
    private static final Map<EntityPlayerMP, Offer> OFFERS = new HashMap<>();
    private static final Map<EntityPlayerMP, Long> LAST_PROMPT = new WeakHashMap<>();
    private int ticks;

    private Transfers() {}

    static void initialize() {
        TransferPacket.initialize();
        FMLCommonHandler.instance()
            .bus()
            .register(new Transfers());
    }

    static void shutdown() {
        OFFERS.clear();
        LAST_PROMPT.clear();
        for (FileCard card : new ArrayList<>(CARDS.keySet())) card.reset();
    }

    static void reserve(FileCard card) {
        if (CARDS.size() >= MAX_PENDING) throw new IllegalStateException("too many pending transfers");
        CARDS.put(card, System.nanoTime());
    }

    static void touch(FileCard card) {
        CARDS.replace(card, System.nanoTime());
    }

    static void release(FileCard card) {
        CARDS.remove(card);
    }

    static boolean offer(FileCard card, String name, byte[] exported) {
        boolean prompted = false;
        long now = System.nanoTime();
        for (Object entity : card.host.world().playerEntities) {
            if (OFFERS.size() >= MAX_PENDING) break;
            if (!(entity instanceof EntityPlayerMP player) || !(player.openContainer instanceof Session session))
                continue;
            if (OFFERS.containsKey(player) || !canTransfer(card, player, session)) continue;
            Long previous = LAST_PROMPT.get(player);
            if (previous != null && now - previous < COOLDOWN) continue;

            Offer offer = new Offer(card, player, session, exported);
            OFFERS.put(player, offer);
            LAST_PROMPT.put(player, now);
            if (offer.upload) offer.send(Op.ASK_UPLOAD, 0, "", null);
            else offer.send(Op.OFFER_DOWNLOAD, exported.length, name, null);
            prompted = true;
        }
        return prompted;
    }

    private static boolean canTransfer(FileCard card, EntityPlayerMP player, Session session) {
        return connected(player) && session.canTransfer(player, card.host)
            && card.host.machine()
                .isRunning()
            && card.installed();
    }

    private static boolean connected(EntityPlayerMP player) {
        return player.playerNetServerHandler != null && player.playerNetServerHandler.playerEntity == player
            && !player.isDead
            && player.playerNetServerHandler.netManager.isChannelOpen();
    }

    static void receive(EntityPlayerMP player, TransferPacket packet) {
        Offer offer = OFFERS.get(player);
        if (offer == null || offer.token != packet.token()
            || !packet.belongsTo(offer.session.windowId, offer.sessionId)) return;
        long now = System.nanoTime();
        if (packet.op() == Op.CANCEL || !offer.current(now) || !offer.accept(packet)) {
            offer.decline();
            return;
        }
        offer.lastPacket = now;
    }

    static void cancel(FileCard card, boolean includeDownloads) {
        for (Offer offer : new ArrayList<>(OFFERS.values())) {
            if (offer.card == card && (includeDownloads || offer.upload)) offer.end(Op.CANCEL);
        }
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || ++ticks % 20 != 0) return;
        long now = System.nanoTime();
        for (Offer offer : new ArrayList<>(OFFERS.values())) {
            if (!offer.current(now)) offer.decline();
        }
        for (Map.Entry<FileCard, Long> entry : new ArrayList<>(CARDS.entrySet())) {
            if (now - entry.getValue() > TransferPacket.TIMEOUT) entry.getKey()
                .expire();
        }
    }

    private static final class Offer {

        private final FileCard card;
        private final EntityPlayerMP player;
        private final Session session;
        private final long sessionId;
        private final long token = ThreadLocalRandom.current()
            .nextLong(1, Long.MAX_VALUE);
        private final boolean upload;
        private long lastPacket = System.nanoTime();
        private String name;
        private byte[] bytes;
        private int offset;

        private Offer(FileCard card, EntityPlayerMP player, Session session, byte[] exported) {
            this.card = card;
            this.player = player;
            this.session = session;
            this.sessionId = session.transferSessionId();
            this.upload = exported == null;
            this.bytes = exported;
        }

        private boolean current(long now) {
            return now - lastPacket <= TransferPacket.TIMEOUT && session.transferSessionId() == sessionId
                && canTransfer(card, player, session);
        }

        private boolean accept(TransferPacket packet) {
            if (!upload) {
                if (packet.op() != Op.NEXT || packet.value() != offset) return false;
                byte[] chunk = TransferPacket.chunk(bytes, offset);
                send(Op.DATA, offset, "", chunk);
                offset += chunk.length;
                if (offset == bytes.length) OFFERS.remove(player);
                return true;
            }

            if (bytes == null) {
                if (packet.op() != Op.START_UPLOAD) return false;
                name = packet.name();
                bytes = new byte[packet.value()];
            } else {
                if (!packet.chunkAt(offset, bytes.length)) return false;
                System.arraycopy(packet.bytes(), 0, bytes, offset, packet.bytes().length);
                offset += packet.bytes().length;
            }
            touch(card);
            if (offset == bytes.length) {
                card.received(name, bytes);
                end(Op.DONE);
                // Multiple terminal users can upload concurrently. Only the first complete file wins.
                for (Offer other : new ArrayList<>(OFFERS.values())) {
                    if (other.card == card && other.upload) other.end(Op.CANCEL);
                }
            } else {
                send(Op.NEXT, offset, "", null);
            }
            return true;
        }

        private void decline() {
            if (OFFERS.get(player) != this) return;
            end(Op.CANCEL);
            if (!upload) return;
            for (Offer other : OFFERS.values()) {
                if (other.card == card && other.upload) return;
            }
            card.expire();
        }

        private void end(Op op) {
            if (!OFFERS.remove(player, this)) return;
            if (connected(player)) send(op, 0, "", null);
        }

        private void send(Op op, int value, String name, byte[] data) {
            TransferPacket.send(player, session.windowId, sessionId, token, op, value, name, data);
        }
    }
}
