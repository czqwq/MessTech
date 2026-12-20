/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet.socket;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.Channel;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.annotation.Nullable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.inet.l3.AddressFilter;
import li.cil.oc2.inet.l4.AbstractSession;
import li.cil.oc2.inet.l4.DatagramSession;
import li.cil.oc2.inet.l4.PortFilter;
import li.cil.oc2.inet.l4.SessionLayer;
import li.cil.oc2.inet.l4.SessionState;
import li.cil.oc2.inet.l4.StreamSession;
import li.cil.oc2.inet.util.ThrottledLogger;

public final class SocketSessionLayer implements SessionLayer {

    private static final Logger LOGGER = LogManager.getLogger(SocketSessionLayer.class);

    private static final ThrottledLogger THROTTLED_LOGGER = new ThrottledLogger(LOGGER, Duration.ofSeconds(1));

    private final SocketManager socketManager;
    private final String originDescription;
    private final SocketManager.ReadySessions ready = new SocketManager.ReadySessions();
    private final AddressFilter filter;
    private final Set<AbstractSession> pendingWrites = new LinkedHashSet<>();
    private final Set<AbstractSession> openSessions = new LinkedHashSet<>();

    public SocketSessionLayer(final String originDescription, final SocketManager socketManager,
        final AddressFilter filter) {
        this.originDescription = originDescription;
        this.socketManager = socketManager;
        this.filter = filter;
    }

    @Override
    public void onTick() {
        // Interface changes can make a previously public destination local.
        if (!openSessions.isEmpty()) {
            for (AbstractSession session : new ArrayList<>(openSessions)) {
                if (!allowed(session)) {
                    closeSession(session);
                    session.expire();
                }
            }
        }
        // A failed flush closes the socket and removes its queue entry.
        if (!pendingWrites.isEmpty()) {
            for (AbstractSession session : new ArrayList<>(pendingWrites)) {
                if (session.isClosed() || !(session instanceof StreamSession stream) || flushStream(stream)) {
                    pendingWrites.remove(session);
                }
            }
        }
    }

    private boolean allowed(AbstractSession session) {
        short port = session.getKey()
            .destinationPort();
        boolean validPort = session instanceof StreamSession ? PortFilter.allowsTcp(port)
            : session instanceof DatagramSession && PortFilter.allowsUdp(port);
        if (!validPort) return false;
        int address = session.getKey()
            .destinationIpAddress();
        if (session.getState() == SessionState.NEW && session.attachment() == null) {
            return filter.permitsNewSession(address);
        }
        return filter.isAllowed(address);
    }

    @Override
    public void onStop() {
        for (final AbstractSession session : new ArrayList<>(openSessions)) {
            closeSession(session);
        }
        openSessions.clear();
        pendingWrites.clear();
        ready.clear();
    }

    @Override
    public void receiveSession(final Receiver receiver) {
        if (processConnects()) {
            return;
        }
        processReads(receiver);
    }

    @Override
    public void sendSession(final AbstractSession session, @Nullable final ByteBuffer data) {
        if (!allowed(session)) {
            closeSession(session);
            session.expire();
            return;
        }
        if (session instanceof final DatagramSession datagram) {
            sendDatagram(datagram, data);
        } else if (session instanceof final StreamSession stream) {
            sendStream(stream);
        } else {
            session.close();
        }
    }

    private boolean processConnects() {
        final Iterator<AbstractSession> iterator = ready.toConnect().iterator();
        while (iterator.hasNext()) {
            final AbstractSession session = iterator.next();
            iterator.remove();
            if (session.isClosed() || !(session instanceof final StreamSession stream)) {
                continue;
            }
            final SocketChannel channel = (SocketChannel) session.attachment();
            if (channel == null) {
                continue;
            }
            try {
                if (channel.finishConnect()) {
                    socketManager.connected(channel);
                    stream.connect();
                }
            } catch (final IOException | SecurityException e) {
                closeSession(session);
                session.close();
            }
            return true;
        }
        return false;
    }

    private void processReads(final Receiver receiver) {
        final Iterator<AbstractSession> iterator = ready.toRead().iterator();
        while (iterator.hasNext()) {
            final AbstractSession session = iterator.next();
            if (session.isClosed()) {
                iterator.remove();
                continue;
            }
            if (session instanceof final StreamSession stream) {
                iterator.remove();
                if (readStream(stream, receiver)) {
                    return;
                }
            } else if (session instanceof final DatagramSession datagram) {
                iterator.remove();
                if (readDatagram(datagram, receiver)) {
                    return;
                }
            } else {
                iterator.remove();
            }
        }
    }

    private boolean readStream(final StreamSession stream, final Receiver receiver) {
        final SocketChannel channel = (SocketChannel) stream.attachment();
        if (channel == null) {
            return false;
        }
        final ByteBuffer buffer = receiver.receive(stream);
        if (buffer == null) {
            return false;
        }
        if (!buffer.hasRemaining()) {
            // Nowhere to put the data; the selector will offer it again.
            receiver.cancel();
            return false;
        }
        final int originalLimit = buffer.limit();
        try {
            // Keep each read proportional to one outgoing frame instead of filling the entire
            // stream buffer before the gateway's frame budget can apply backpressure.
            buffer.limit(Math.min(originalLimit, buffer.position() + StreamSession.DEFAULT_MAX_SEGMENT_SIZE));
            final int read = channel.read(buffer);
            if (read < 0) {
                stream.finishReceiving();
                socketManager.stopReading(channel);
                receiver.cancel();
                return false;
            }
            if (read == 0) {
                receiver.cancel();
                return false;
            }
            return true;
        } catch (final IOException | SecurityException e) {
            receiver.cancel();
            closeSession(stream);
            stream.close();
            return false;
        } finally {
            buffer.limit(originalLimit);
        }
    }

    private boolean readDatagram(final DatagramSession session, final Receiver receiver) {
        final DatagramChannel channel = (DatagramChannel) session.attachment();
        if (channel == null) {
            return false;
        }
        final ByteBuffer buffer = receiver.receive(session);
        if (buffer == null) {
            receiver.cancel();
            return false;
        }
        try {
            if (channel.receive(buffer) == null) {
                receiver.cancel();
                return false;
            }
            return true;
        } catch (final IOException | SecurityException e) {
            receiver.cancel();
            closeSession(session);
            session.close();
            return false;
        }
    }

    private void sendDatagram(final DatagramSession session, @Nullable final ByteBuffer data) {
        try {
            switch (session.getState()) {
                case NEW -> {
                    final DatagramChannel channel = socketManager.openDatagramChannel(session, ready);
                    session.attach(channel);
                    openSessions.add(session);
                    channel.connect(session.getDestination());
                    THROTTLED_LOGGER.info(
                        "Internet gateway at {} opening datagram socket to {}.",
                        originDescription,
                        session.getDestination());
                    writeDatagram(channel, data);
                }
                case ESTABLISHED -> {
                    final DatagramChannel channel = (DatagramChannel) session.attachment();
                    if (channel != null) {
                        writeDatagram(channel, data);
                    }
                }
                case FINISH, REJECT, EXPIRED -> closeSession(session);
            }
        } catch (final IOException | SecurityException e) {
            closeSession(session);
            session.close();
        }
    }

    private void writeDatagram(final DatagramChannel channel, @Nullable final ByteBuffer data) throws IOException {
        if (data == null || !data.hasRemaining()) {
            return;
        }
        channel.write(data);
    }

    private void sendStream(final StreamSession stream) {
        try {
            switch (stream.getState()) {
                case NEW -> {
                    if (stream.attachment() == null) {
                        final SocketChannel channel = socketManager.openSocketChannel(stream, ready);
                        stream.attach(channel);
                        openSessions.add(stream);
                        THROTTLED_LOGGER.info(
                            "Internet gateway at {} connecting to {}.",
                            originDescription,
                            stream.getDestination());
                        if (channel.connect(stream.getDestination())) {
                            socketManager.connected(channel);
                            stream.connect();
                        }
                    }
                }
                case ESTABLISHED -> {
                    if (!flushStream(stream)) {
                        pendingWrites.add(stream);
                    }
                }
                case FINISH -> {
                    flushStream(stream);
                    closeSession(stream);
                }
                case REJECT, EXPIRED -> closeSession(stream);
            }
        } catch (final IOException | SecurityException e) {
            closeSession(stream);
            stream.close();
        }
    }

    private boolean flushStream(final StreamSession stream) {
        final SocketChannel channel = (SocketChannel) stream.attachment();
        if (channel == null || !channel.isOpen()) {
            return true;
        }
        try {
            final ByteBuffer data = stream.getSendBuffer();
            if (data.hasRemaining() && channel.isConnected()) {
                channel.write(data);
            }
            if (data.hasRemaining()) {
                return false;
            }
            if (stream.isGuestHalfClosed() && channel.isConnected()
                && !channel.socket()
                    .isOutputShutdown()) {
                channel.shutdownOutput();
            }
            return true;
        } catch (final IOException | SecurityException e) {
            closeSession(stream);
            stream.close();
            return true;
        }
    }

    private void closeSession(final AbstractSession session) {
        openSessions.remove(session);
        pendingWrites.remove(session);
        ready.toRead().remove(session);
        ready.toConnect().remove(session);

        final Object attachment = session.attachment();
        session.attach(null);
        if (attachment instanceof final Channel channel) {
            try {
                channel.close();
            } catch (final IOException | SecurityException e) {
                // Nothing useful to do about a channel that will not close.
            }
        }
    }

}
