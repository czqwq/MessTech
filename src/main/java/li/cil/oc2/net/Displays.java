/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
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
        viewer.releaseKeyboard();
        if (session.mode() == 5) {
            viewer.keyboard = session;
            viewer.gui = null;
        } else {
            viewer.gui = new Subscription(session, session.host == null ? session.peripheral : session.host, token);
        }
    }

    static void close(EntityPlayerMP player, Session session) {
        Audience viewer = READERS.get(player);
        if (viewer == null) return;
        if (viewer.gui != null && viewer.gui.session == session) viewer.gui = null;
        if (viewer.keyboard == session) viewer.releaseKeyboard();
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
        Subscription view = viewer.find(tile);
        if (view == null) {
            if (viewer.screens.size() >= VIEW_LIMIT) return;
            view = new Subscription(null, tile, request.token);
            viewer.screens.add(view);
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
        Audience viewer = READERS.remove(player);
        if (viewer != null) viewer.releaseKeyboard();
    }

    static void clear() {
        for (Audience viewer : READERS.values()) viewer.releaseKeyboard();
        READERS.clear();
        STREAMS.clear();
    }

    /** A burst larger than the per-tick allowance becomes one snapshot, never a truncated escape sequence. */
    static final class Pending {

        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private boolean retained;
        private boolean replace;
        private byte[] delta;
        private byte[] consoleSnapshot;
        private byte[] screenSnapshot;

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

        byte[] snapshot(Terminal terminal, boolean console) {
            // All subscriptions to this source observe the same terminal for the duration of flush().
            if (console) {
                if (consoleSnapshot == null) consoleSnapshot = terminal.snapshot();
                return consoleSnapshot;
            }
            if (screenSnapshot == null) screenSnapshot = terminal.snapshot(0);
            return screenSnapshot;
        }

        boolean finish() {
            if (!retained) return false;
            retained = false;
            replace = false;
            buffer.reset();
            delta = null;
            consoleSnapshot = null;
            screenSnapshot = null;
            return true;
        }
    }

    private static final class Audience {

        private final List<Subscription> screens = new ArrayList<>();
        private Subscription gui;
        private Session keyboard;
        private int budget = BURST;

        private Subscription find(DeviceTile tile) {
            for (Subscription subscription : screens) if (subscription.source == tile) return subscription;
            return null;
        }

        private void releaseKeyboard() {
            if (keyboard == null) return;
            keyboard.releaseKeys();
            keyboard = null;
        }

        private boolean flush(EntityPlayerMP player) {
            if (!Packets.online(player)) {
                releaseKeyboard();
                return false;
            }
            // Vanilla and other mods sometimes replace openContainer without invoking onContainerClosed.
            if (keyboard != null && !keyboard.isCurrent()) releaseKeyboard();
            budget = Math.min(BURST, budget + BYTES_PER_TICK);
            boolean reserved = false;
            if (gui != null) {
                if (!gui.session.isCurrent()) {
                    gui = null;
                } else {
                    int spent = gui.send(player, budget);
                    if (spent < 0) reserved = true;
                    else budget -= spent;
                }
            }
            screens.removeIf(view -> {
                DeviceTile tile = (DeviceTile) view.source;
                return view.expires < Packets.tick() || !Session.nearby(player, tile) || !tile.canUse(player);
            });
            // If a full snapshot did not fit, save the spare bandwidth for it instead of allowing an
            // earlier high-output screen to monopolize the same budget on every tick.
            int deferred = 0;
            for (int i = 0; i < screens.size(); i++) {
                int spent = screens.get(i)
                    .send(player, reserved ? 0 : budget);
                if (spent >= 0) budget -= spent;
                else if (!reserved) {
                    deferred = i;
                    reserved = true;
                }
            }
            if (deferred != 0) Collections.rotate(screens, -deferred);
            return gui != null || keyboard != null || !screens.isEmpty();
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

        /** Returns the charged bytes, or -1 when this update must wait for more bandwidth. */
        private int send(EntityPlayerMP player, int budget) {
            pending.retained = true;
            boolean snapshot = fresh || pending.replace;
            boolean checkpoint = !snapshot && pending.buffer.size() == 0;
            if (checkpoint && Packets.tick() < nextCheckpoint) return 0;
            // Recover complete parser state on the next available tick if a reader fell behind.
            if (!checkpoint && (budget <= 0 || !snapshot && budget < pending.buffer.size())) {
                fresh = true;
                return -1;
            }
            int kind = snapshot ? Update.SNAPSHOT : checkpoint ? Update.CHECKPOINT : Update.DELTA;
            Update frame = new Update(kind, player.dimension, session == null ? 0 : session.windowId, token);
            if (session == null) {
                DeviceTile tile = (DeviceTile) source;
                frame.x = tile.xCoord;
                frame.y = tile.yCoord;
                frame.z = tile.zCoord;
            }
            frame.sequence = sequence;
            if (checkpoint) {
                nextCheckpoint = Packets.tick() + 40;
                Packets.send(player, frame);
                return 0;
            }
            if (snapshot) {
                Terminal screen = session != null ? session.terminal
                    : source instanceof MachineHost host ? host.terminal()
                        : SerialDevices.terminal((DeviceTile) source);
                frame.bytes = pending.snapshot(screen, session != null);
                if (frame.bytes.length > budget) {
                    fresh = true;
                    return -1;
                }
            } else {
                frame.bytes = pending.delta();
            }
            sequence++;
            nextCheckpoint = Packets.tick() + 40;
            Packets.send(player, frame);
            fresh = false;
            return frame.bytes.length;
        }
    }
}
