/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.Config;
import li.cil.oc2.inet.l2.LinkLocalLayer;
import li.cil.oc2.inet.l3.AddressFilter;
import li.cil.oc2.inet.l3.NetworkLayer;
import li.cil.oc2.inet.l4.SessionLimits;
import li.cil.oc2.inet.l4.StreamSession;
import li.cil.oc2.inet.l4.TokenBucket;
import li.cil.oc2.inet.l4.TransportLayer;
import li.cil.oc2.inet.socket.SocketManager;
import li.cil.oc2.inet.socket.SocketSessionLayer;
import li.cil.oc2.inet.util.ThrottledLogger;

/** One non-blocking socket selector per server. No worker is started for the default disabled configuration. */
final class InternetManager implements AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(InternetManager.class);
    private static final ThrottledLogger ERRORS = new ThrottledLogger(LOG, Duration.ofMinutes(1));
    private static final int SESSIONS_PER_GATEWAY = 16;
    private static final int NEW_SESSIONS_PER_SECOND = 4;
    private static final long SESSION_TIMEOUT = TimeUnit.SECONDS.toNanos(60);
    private static final long NETWORK_REFRESH = TimeUnit.SECONDS.toNanos(5);

    private final List<String> rules = new ArrayList<>(Config.internetAllowedHosts);
    private final AddressFilter filter = new AddressFilter(rules);
    private final int total = Config.internetSessionsTotal;
    private final int rate = Config.internetBytesPerSecond;
    private final int aggregateRate = Config.internetBytesPerSecondTotal;
    private final SessionLimits limits = new SessionLimits(SESSIONS_PER_GATEWAY, total);
    private final FrameBudget outbound = new FrameBudget(aggregateRate, System.nanoTime());
    private final FrameBudget inbound = new FrameBudget(aggregateRate, System.nanoTime());
    private final List<InternetConnection> connections = new CopyOnWriteArrayList<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "OC2 Internet");
        thread.setDaemon(true);
        return thread;
    });

    private SocketManager sockets;
    private volatile boolean ready;
    private boolean refreshDue = true;
    private boolean started;
    private long refreshed;
    private int rotation;

    boolean matchesConfiguration() {
        return Config.internetEnabled && rules.equals(Config.internetAllowedHosts)
            && rate == Config.internetBytesPerSecond
            && aggregateRate == Config.internetBytesPerSecondTotal
            && total == Config.internetSessionsTotal;
    }

    boolean available() {
        return ready;
    }

    InternetConnection connect(String origin, int address) {
        if (!filter.hasCandidates() || connections.size() >= total) return null;
        InternetConnection connection = new InternetConnection(origin, address, rate);
        connections.add(connection);
        return connection;
    }

    void tick() {
        // A slow network must never queue work faster than a single worker can drain it.
        if (connections.isEmpty() || !busy.compareAndSet(false, true)) return;
        started = true;
        worker.execute(() -> {
            try {
                process();
            } catch (IOException | RuntimeException e) {
                ready = false;
                closeSockets();
                ERRORS.error("Internet gateway suspended after a network error.", e);
            } finally {
                busy.set(false);
            }
        });
    }

    LinkLocalLayer buildStack(String origin, int address) {
        SocketSessionLayer transport = new SocketSessionLayer(origin, sockets, filter);
        TransportLayer sessions = new TransportLayer(
            transport,
            limits,
            new TokenBucket(SESSIONS_PER_GATEWAY, NEW_SESSIONS_PER_SECOND),
            connections::size,
            StreamSession.TcpConfig.DEFAULT,
            SESSION_TIMEOUT);
        return new LinkLocalLayer(new NetworkLayer(sessions, filter), address);
    }

    private void process() throws IOException {
        for (InternetConnection connection : connections) {
            if (connection.isStopped()) {
                connection.shutdown();
                connections.remove(connection);
            }
        }
        if (connections.isEmpty()) {
            closeSockets();
            refreshDue = true;
            return;
        }
        long now = System.nanoTime();
        filter.beginTick();
        if (refreshDue || now - refreshed >= NETWORK_REFRESH) {
            refreshDue = false;
            refreshed = now;
            filter.refresh();
        }
        if (!filter.hasDestinations()) {
            if (sockets != null) closeSockets();
            return;
        }
        if (sockets == null) sockets = new SocketManager();
        ready = true;
        sockets.poll();
        // Rotate the first adapter so that a busy segment cannot permanently starve later ones.
        InternetConnection[] snapshot = connections.toArray(new InternetConnection[0]);
        int first = Math.floorMod(rotation++, snapshot.length);
        for (int index = 0; index < snapshot.length; ++index) {
            InternetConnection connection = snapshot[(first + index) % snapshot.length];
            if (!connection.isStopped()) {
                try {
                    connection.process(this, outbound, inbound, now);
                } catch (RuntimeException e) {
                    connection.stop();
                    ERRORS.error("Could not process an OC2 gateway frame.", e);
                }
            }
        }
    }

    private void closeSockets() {
        ready = false;
        for (InternetConnection connection : connections) {
            try {
                connection.shutdown();
            } catch (RuntimeException e) {
                ERRORS.error("Could not close an OC2 gateway.", e);
            }
            connections.remove(connection);
        }
        if (sockets != null) {
            sockets.close();
            sockets = null;
        }
    }

    @Override
    public void close() {
        for (InternetConnection connection : connections) connection.stop();
        if (started) worker.execute(this::closeSockets);
        worker.shutdown();
        try {
            if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                LOG.warn("OC2 gateway worker is still shutting down.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                .interrupt();
        }
    }
}
