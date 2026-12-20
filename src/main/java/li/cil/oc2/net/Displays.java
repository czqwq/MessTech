package li.cil.oc2.net;

import java.io.ByteArrayOutputStream;
import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.terminal.Terminal;

/** Server-thread fan-out. Only active readers hold a stream. Output is batched once per source per tick. */
final class Displays {

    private static final int VIEW_TICKS = 80;
    private static final int VIEW_LIMIT = 16;
    private static final int BURST = Update.MAX_FRAME * 3;
    private static final int BYTES_PER_TICK = 8192;
    private static final Map<Object, Pending> STREAMS = new IdentityHashMap<>();
    private static final Map<EntityPlayerMP, Audience> READERS = new IdentityHashMap<>();

    private Displays() {}

    static void output(Object source, byte[] bytes) {
        Pending pending = STREAMS.get(source);
        if (pending != null && bytes != null) pending.append(bytes);
    }

    static void refresh(Object source) {
        Pending pending = STREAMS.get(source);
        if (pending != null) pending.replace = true;
    }

    static void open(EntityPlayerMP player, Session session, long token) {
        Audience viewer = READERS.computeIfAbsent(player, unused -> new Audience());
        viewer.gui = new Subscription(session, session.host == null ? session.peripheral : session.host, token);
    }

    static void close(EntityPlayerMP player, Session session) {
        Audience viewer = READERS.get(player);
        if (viewer != null && viewer.gui != null && viewer.gui.session == session) viewer.gui = null;
    }

    static void resync(EntityPlayerMP player, Session session) {
        Audience viewer = READERS.get(player);
        if (viewer != null && viewer.gui != null && viewer.gui.session == session) viewer.gui.fresh = true;
    }

    static void history(EntityPlayerMP player, Session session, long before) {
        Audience viewer = READERS.get(player);
        if (viewer == null || viewer.gui == null
            || viewer.gui.session != session
            || viewer.gui.fresh
            || viewer.budget < Update.MAX_FRAME) return;
        Update response = new Update(Update.HISTORY, player.dimension, session.windowId, viewer.gui.token);
        response.bytes = session.terminal.historyBefore(before);
        viewer.budget -= response.bytes.length;
        Packets.send(player, response);
    }

    static void watch(EntityPlayerMP player, Command request) {
        World world = player.worldObj;
        if (player.getDistanceSq(request.a + 0.5, request.b + 0.5, request.c + 0.5) > 64
            || !world.blockExists(request.a, request.b, request.c)
            || !(world.getTileEntity(request.a, request.b, request.c) instanceof DeviceTile tile)
            || (!(tile instanceof MachineHost) && !"terminal".equals(tile.kind()))
            || !tile.canUse(player)) return;
        Audience viewer = READERS.computeIfAbsent(player, unused -> new Audience());
        Subscription view = viewer.screens.get(tile);
        if (view == null) {
            if (viewer.screens.size() >= VIEW_LIMIT) return;
            view = new Subscription(null, tile, request.token);
            viewer.screens.put(tile, view);
        } else if (view.token != request.token) {
            if (Packets.tick() < view.nextChange) return;
            view.token = request.token;
            view.fresh = true;
        }
        view.expires = Packets.tick() + VIEW_TICKS;
        view.nextChange = Packets.tick() + 10;
    }

    static void flush() {
        READERS.entrySet()
            .removeIf(
                entry -> !entry.getValue()
                    .flush(entry.getKey()));
        STREAMS.values()
            .removeIf(pending -> !pending.finish());
    }

    static void remove(EntityPlayerMP player) {
        READERS.remove(player);
    }

    static void clear() {
        READERS.clear();
        STREAMS.clear();
    }

    /** A burst larger than the per-tick allowance becomes one snapshot, never a truncated escape sequence. */
    static final class Pending {

        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private boolean retained;
        private boolean replace;
        private byte[] delta;

        void append(byte[] bytes) {
            if (replace) return;
            if (bytes.length > BYTES_PER_TICK - buffer.size()) {
                replace = true;
            } else {
                buffer.write(bytes, 0, bytes.length);
            }
        }

        byte[] delta() {
            if (replace) return null;
            if (delta == null) delta = buffer.toByteArray();
            return delta;
        }

        boolean finish() {
            if (!retained) return false;
            retained = false;
            replace = false;
            buffer.reset();
            delta = null;
            return true;
        }
    }

    private static final class Audience {

        private final Map<DeviceTile, Subscription> screens = new IdentityHashMap<>();
        private Subscription gui;
        private int budget = BURST;

        private boolean flush(EntityPlayerMP player) {
            if (!Packets.online(player)) return false;
            budget = Math.min(BURST, budget + BYTES_PER_TICK);
            if (gui != null) {
                if (player.openContainer != gui.session || !gui.session.canInteractWith(player)) {
                    gui = null;
                } else {
                    budget -= gui.send(player, budget);
                }
            }
            screens.entrySet()
                .removeIf(entry -> {
                    DeviceTile tile = entry.getKey();
                    Subscription view = entry.getValue();
                    if (view.expires < Packets.tick() || !Session.nearby(player, tile) || !tile.canUse(player))
                        return true;
                    budget -= view.send(player, budget);
                    return false;
                });
            return gui != null || !screens.isEmpty();
        }
    }

    private static final class Subscription {

        private final Session session;
        private final Object source;
        private final Pending pending;
        private long token;
        private long expires;
        private long nextChange;
        private long nextCheckpoint;
        private boolean fresh = true;
        private int sequence;

        private Subscription(Session session, Object source, long token) {
            this.session = session;
            this.source = source;
            this.token = token;
            pending = STREAMS.computeIfAbsent(source, unused -> new Pending());
        }

        private int send(EntityPlayerMP player, int budget) {
            pending.retained = true;
            boolean snapshot = fresh || pending.replace;
            boolean checkpoint = !snapshot && pending.buffer.size() == 0;
            if (checkpoint && Packets.tick() < nextCheckpoint) return 0;
            // Recover complete parser state on the next available tick if a reader fell behind.
            if (budget < (snapshot ? Update.MAX_FRAME : pending.buffer.size())) {
                fresh = true;
                return 0;
            }
            int kind = snapshot ? Update.SNAPSHOT : checkpoint ? Update.CHECKPOINT : Update.DELTA;
            Update frame = new Update(kind, player.dimension, session == null ? 0 : session.windowId, token);
            if (session == null) {
                DeviceTile tile = (DeviceTile) source;
                frame.x = tile.xCoord;
                frame.y = tile.yCoord;
                frame.z = tile.zCoord;
            }
            nextCheckpoint = Packets.tick() + 40;
            frame.sequence = sequence;
            if (checkpoint) {
                Packets.send(player, frame);
                return 0;
            }
            sequence++;
            if (snapshot) {
                if (session != null) {
                    frame.bytes = session.terminal.snapshot();
                } else {
                    Terminal screen = source instanceof MachineHost host ? host.terminal()
                        : SerialDevices.terminal((DeviceTile) source);
                    frame.bytes = screen.snapshot(0);
                }
            } else {
                frame.bytes = pending.delta();
            }
            Packets.send(player, frame);
            fresh = false;
            return frame.bytes.length;
        }
    }
}
