/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import li.cil.oc2.Config;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.vm.MountContext;

/**
 * Viewers renew a short lease and acknowledge individual bands. Round-robin scheduling and one global
 * byte budget bound total network use even when a room contains multiple displays and players.
 */
public final class ProjectorStreams {

    private static final String STATE = "projection";
    private static final int POWER_ON_DELAY = 5;
    private static final int LEASE_TICKS = 45;
    private static final int MAX_VIEWS_PER_PLAYER = 16;
    static final int WATCH_DISTANCE_SQUARED = 64 * 64;
    private static final Map<DeviceTile, Screen> SCREENS = new IdentityHashMap<>();
    private static final Deque<View> VIEWS = new ArrayDeque<>();
    private static ThreadPoolExecutor encoders;
    private static long clock;
    // Count twentieths of bytes to retain fractional credit at low rates. Allow one packet of debt.
    private static long credit;

    private ProjectorStreams() {}

    static void initialize() {
        ProjectorNetwork.initialize();
        FMLCommonHandler.instance()
            .bus()
            .register(new ProjectorStreams());
    }

    static void shutdown() {
        if (encoders != null) {
            encoders.shutdownNow();
            encoders = null;
        }
        VIEWS.clear();
        SCREENS.clear();
        clock = 0;
        credit = 0;
    }

    static void mount(MountContext context, DeviceTile tile) throws IOException {
        if (SCREENS.containsKey(tile)) throw new MountContext.Failure("device_does_not_fit");
        // The last encoded frame can be just as large as the live framebuffer. Transient copies
        // belong to the globally bounded encoder pool, not to an unbounded queue on every screen.
        context.reserve(2 * Framebuffer.SIZE + 4096);
        context.identity("projector/" + tile.deviceId());
        Screen screen = new Screen(tile);
        context.add(-1, screen.framebuffer, null);
        context.state(screen.framebuffer);
        context.onTick(screen::capture);
        context.onClose(screen::close);
        SCREENS.put(tile, screen);
    }

    static boolean mounted(DeviceTile tile) {
        return SCREENS.containsKey(tile);
    }

    /** Positive while projecting, negative when the lens should glow red, zero when detached. */
    public static long session(DeviceTile tile) {
        return tile.active() ? tile.data()
            .getLong(STATE) : 0L;
    }

    static void watch(DeviceTile tile, long session, EntityPlayerMP player, int[] seen, boolean framed) {
        Screen screen = SCREENS.get(tile);
        if (screen == null || !screen.powered
            || session != screen.token
            || Config.projectorAverageMaxBytesPerSecond <= 0) {
            return;
        }
        int count = 0;
        for (View view : VIEWS) {
            if (view.player != player) continue;
            if (view.screen == screen) {
                view.framed |= framed;
                if (clock - view.lastWatch >= 5) view.acknowledge(seen);
                return;
            }
            count++;
        }
        if (count < MAX_VIEWS_PER_PLAYER) VIEWS.addLast(new View(screen, player, seen, framed));
    }

    @SubscribeEvent
    public void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        clock++;
        // The VM may still be executing its last cycle budget. Only read the tile here, never MMIO.
        for (Screen screen : SCREENS.values()) screen.updatePower();
        int rate = Config.projectorAverageMaxBytesPerSecond;
        credit = Math.min(10L * rate, credit + rate);
        VIEWS.removeIf(view -> !view.valid());
        int idle = 0;
        int sent = 0;
        while (credit > 0 && idle < VIEWS.size() && sent < 64) {
            View view = VIEWS.removeFirst();
            int bytes = view.sendNext();
            VIEWS.addLast(view);
            if (bytes > 0) {
                credit -= bytes * 20L;
                sent++;
                idle = 0;
            } else {
                idle++;
            }
        }
        // A newly arrived player may still require every strip while another needed only a single one.
        // Give each a chance to finish the current image before replacing it. Do not wait for an ACK.
        for (View view : VIEWS) {
            if (view.screen.encoded[0] != null && !view.delivery.offered(view.screen.revisions)) {
                view.screen.requested = false;
            }
        }
    }

    private static ThreadPoolExecutor pool() {
        if (encoders == null) {
            encoders = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4), task -> {
                Thread thread = new Thread(task, "OC2 projector encoder");
                thread.setDaemon(true);
                return thread;
            });
            encoders.allowCoreThreadTimeOut(true);
        }
        return encoders;
    }

    private static final class Screen {

        private final DeviceTile tile;
        private final Framebuffer framebuffer = new Framebuffer();
        private long token = newToken();
        private final byte[][] encoded = new byte[Framebuffer.BAND_COUNT][];
        private int[] revisions = new int[Framebuffer.BAND_COUNT];
        private Future<byte[][]> job;
        private int warmup;
        private boolean powered;
        private boolean requested;
        private boolean invalidate;
        private long lastWatch = -1;

        private static long newToken() {
            return ThreadLocalRandom.current()
                .nextLong(1, Long.MAX_VALUE);
        }

        private Screen(DeviceTile tile) {
            this.tile = tile;
        }

        private void publish(long value) {
            if (!ProjectorDevices.loaded(tile)) return;
            if (session(tile) == value) return;
            if (value == 0) tile.data()
                .removeTag(STATE);
            else tile.data()
                .setLong(STATE, value);
            if (tile.active() != (value != 0)) tile.setActive(value != 0);
            else tile.sync();
        }

        private boolean drawPower() {
            if (!Config.projectorsUseEnergy()) return true;
            if (!tile.consumeEnergy(Config.projectorEnergyPerTick, true)) {
                warmup = 0;
                return false;
            }
            if (warmup < POWER_ON_DELAY) warmup++;
            return warmup >= POWER_ON_DELAY && tile.consumeEnergy(Config.projectorEnergyPerTick, false);
        }

        private void updatePower() {
            boolean loaded = ProjectorDevices.loaded(tile);
            boolean next = loaded && drawPower();
            if (!loaded) warmup = 0;
            if (powered && !next) {
                // Discard any completion from the previous power cycle, including delayed client packets.
                token = newToken();
                if (job != null) job.cancel(false);
                job = null;
                Arrays.fill(encoded, null);
                revisions = new int[Framebuffer.BAND_COUNT];
                requested = false;
                lastWatch = -1;
                invalidate = true;
            }
            powered = next;
            if (loaded) publish(powered ? token : -token);
        }

        // Called with this VM paused. Never hand a World or the live MMIO buffer to the worker.
        private void capture() {
            if (invalidate) {
                framebuffer.invalidate();
                invalidate = false;
            }
            if (job != null && job.isDone()) complete();
            if (lastWatch < 0) return;
            if (clock - lastWatch > LEASE_TICKS && job == null) {
                Arrays.fill(encoded, null);
                // Keep the counters monotonic for clients returning to this same session.
                requested = false;
                framebuffer.invalidate();
                lastWatch = -1;
                return;
            }
            // A request already spent a turn in the send queue while credit was available. Rechecking
            // credit here would starve this display when a different one sends a large band each turn.
            if (!powered || !requested || job != null || !framebuffer.changed()) return;
            ThreadPoolExecutor pool = pool();
            if (pool.getQueue()
                .remainingCapacity() <= 0) return;
            byte[][] bands = framebuffer.snapshot();
            job = pool.submit(() -> PixelBands.encode(bands));
            requested = false;
        }

        private void complete() {
            try {
                byte[][] changed = job.get();
                int[] next = revisions;
                for (int i = 0; i < changed.length; i++) {
                    if (changed[i] != null && !Arrays.equals(changed[i], encoded[i])) {
                        if (next == revisions) next = revisions.clone();
                        encoded[i] = changed[i];
                        if (++next[i] == 0) next[i]++;
                    }
                }
                revisions = next;
            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                    .interrupt();
                framebuffer.invalidate();
            } catch (ExecutionException | CancellationException problem) {
                OC2.LOG.warn("Unable to compress OC2 projector pixels", problem);
                framebuffer.invalidate();
            } finally {
                job = null;
                requested = false;
            }
        }

        private void close() {
            if (job != null) job.cancel(false);
            if (SCREENS.remove(tile, this)) publish(0);
            VIEWS.removeIf(view -> view.screen == this);
        }
    }

    private static final class View {

        private final Screen screen;
        private final EntityPlayerMP player;
        private final FrameDelivery delivery;
        private long lastWatch;
        private boolean framed;

        private View(Screen screen, EntityPlayerMP player, int[] seen, boolean framed) {
            this.screen = screen;
            this.player = player;
            this.framed = framed;
            delivery = new FrameDelivery(seen);
            lastWatch = clock;
            screen.lastWatch = clock;
        }

        private void acknowledge(int[] seen) {
            lastWatch = clock;
            screen.lastWatch = clock;
            delivery.acknowledge(seen, clock);
        }

        private boolean valid() {
            DeviceTile tile = screen.tile;
            return clock - lastWatch <= LEASE_TICKS && screen.powered
                && !player.isDead
                && player.worldObj == tile.getWorldObj()
                && ProjectorDevices.loaded(tile)
                && player.getDistanceSq(tile.xCoord + 0.5, tile.yCoord + 0.5, tile.zCoord + 0.5)
                    <= WATCH_DISTANCE_SQUARED
                && player.playerNetServerHandler != null
                && player.playerNetServerHandler.netManager.isChannelOpen();
        }

        private int sendNext() {
            if (screen.encoded[0] == null) {
                // A new display or an expired cache needs a full capture before its first packet.
                screen.requested = true;
                return 0;
            }
            int band = delivery.next(screen.revisions, clock);
            if (delivery.lastInBatch()) screen.requested = true;
            if (band < 0) return 0;
            int[] commit = framed && delivery.lastInBatch() ? screen.revisions : null;
            return ProjectorNetwork.send(
                screen.tile,
                screen.token,
                band,
                screen.revisions[band],
                screen.encoded[band],
                player,
                framed,
                commit);
        }
    }
}
