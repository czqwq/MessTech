/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

import org.junit.Test;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import li.cil.oc2.energy.Energy.ItemCosts;
import li.cil.oc2.terminal.Terminal;

public class PacketsTest {

    @Test
    public void controlRequiresAWindowAndNonzeroSession() {
        for (Packets.Action action : Packets.Action.values()) {
            Command request = new Command(Command.POWER, -42, 100, -1909L);
            request.a = action.ordinal();
            Command decoded = transmit(request, new Command());
            assertTrue(decoded.valid);
            assertEquals(100, decoded.window);
            assertEquals(-42, decoded.dimension);
            assertEquals(-1909L, decoded.token);
            assertEquals(request.a, decoded.a);
        }
        Command invalid = new Command(Command.POWER, 0, 100, 1);
        invalid.a = 255;
        assertFalse(transmit(invalid, new Command()).valid);
        assertFalse(transmit(new Command(Command.RESYNC, 0, 0, 1), new Command()).valid);
        assertFalse(transmit(new Command(Command.SWITCH, 0, 10, 0), new Command()).valid);
        Command watch = new Command(Command.WATCH, 0, 0, 9);
        watch.a = -1000;
        watch.b = 255;
        watch.c = 1234567;
        Command view = transmit(watch, new Command());
        assertTrue(view.valid);
        assertEquals(-1000, view.a);
        assertEquals(255, view.b);
        assertEquals(1234567, view.c);
        watch.window = 2;
        assertFalse(transmit(watch, new Command()).valid);
    }

    @Test
    public void boundInputKeysAndSerialConfiguration() {
        Command request = new Command(Command.INPUT, 0, 2, 1);
        request.bytes = new byte[Command.MAX_INPUT];
        request.bytes[Command.MAX_INPUT - 1] = -1;
        Command received = transmit(request, new Command());
        assertTrue(received.valid);
        assertArrayEquals(request.bytes, received.bytes);
        request.bytes = new byte[0];
        assertFalse(transmit(request, new Command()).valid);
        request.bytes = new byte[Command.MAX_INPUT + 1];
        assertFalse(transmit(request, new Command()).valid);
        Command key = new Command(Command.KEY, 0, 2, 1);
        key.a = Command.MAX_KEY;
        key.b = 1;
        assertTrue(transmit(key, new Command()).valid);
        key.b = 2;
        assertFalse(transmit(key, new Command()).valid);
        key.b = 0;
        key.a++;
        assertFalse(transmit(key, new Command()).valid);
        Command serial = new Command(Command.CONFIGURE, 0, 2, 1);
        serial.a = 254;
        serial.b = 115200;
        assertTrue(transmit(serial, new Command()).valid);
        serial.a++;
        assertFalse(transmit(serial, new Command()).valid);
        serial.a = 0;
        serial.b = 299;
        assertFalse(transmit(serial, new Command()).valid);
    }

    @Test
    public void settingsAreDisplayOnlyAndFullWidthCountersSurvive() {
        int[] local = DisplayConfig.current();
        Update setup = new Update(Update.SETTINGS, 0, 0, 0);
        setup.linux = true;
        setup.settings = local.clone();
        setup.settings[1] = 4_321_024;
        setup.settings[8] = 3_654_321;
        Update login = transmit(setup, new Update());
        assertTrue(login.valid);
        assertTrue(login.linux);
        try {
            DisplayConfig.apply(login.settings);
            assertEquals(4_321_024, DisplayConfig.capacity("memory_medium"));
            assertEquals(3_654_321, DisplayConfig.frequency("cpu_z80"));
            assertArrayEquals(local, DisplayConfig.current());
        } finally {
            DisplayConfig.apply(null);
        }
        assertEquals(local[8], DisplayConfig.frequency("cpu_z80"));
        Update state = new Update(Update.STATUS, 4, 100, 23);
        state.status = new Update.Status(
            3,
            false,
            true,
            true,
            749_999,
            750_000,
            Integer.MAX_VALUE,
            254,
            115_200,
            "gui.oc2.computer.bus_state.incomplete");
        Update copy = transmit(state, new Update());
        assertTrue(copy.valid);
        assertEquals(state.status, copy.status);
    }

    @Test
    public void tooltipEnergyIsScopedToTheConnectionAndAcceptsZeroRates() {
        DisplayConfig.Costs local = DisplayConfig.Costs.current();
        Update setup = new Update(Update.COSTS, 0, 0, 0);
        setup.costs = new DisplayConfig.Costs(137, new ItemCosts(false, 0, 1, 0.125, 3.75, 0, 20, 0, 40, 50, 0, 70));
        Update copy = transmit(setup, new Update());
        assertTrue(copy.valid);
        assertEquals(setup.costs, copy.costs);
        try {
            DisplayConfig.applyCosts(copy.costs);
            assertEquals(137, DisplayConfig.robotCapacity());
            assertEquals(local, DisplayConfig.Costs.current());
        } finally {
            DisplayConfig.apply(null);
        }
        assertEquals(local.robotCapacity(), DisplayConfig.robotCapacity());
        setup.costs = new DisplayConfig.Costs(0, local.values());
        assertTrue(transmit(setup, new Update()).valid);
        setup.costs = new DisplayConfig.Costs(-1, local.values());
        assertFalse(transmit(setup, new Update()).valid);
        setup.costs = new DisplayConfig.Costs(137, new ItemCosts(true, 1, 2, Double.NaN, 0, 0, 0, 0, 0, 0, 0, 0));
        assertFalse(transmit(setup, new Update()).valid);
        setup.costs = new DisplayConfig.Costs(137, new ItemCosts(true, 1, 2, 0, 0, 0, 0, 0, 0, 0, 0, -1));
        assertFalse(transmit(setup, new Update()).valid);
    }

    @Test
    public void keyboardStateRepairsLostReleaseAndReplaysHeldKeysAfterRemount() {
        Command update = new Command(Command.KEY_STATE, 0, 1, 26L);
        update.keys = new BitSet();
        update.keys.set(42);
        update.keys.set(Command.MAX_KEY);
        Command copy = transmit(update, new Command());
        assertTrue(copy.valid);
        assertEquals(update.keys, copy.keys);
        BitSet held = new BitSet();
        held.set(42);
        held.set(48);
        List<Integer> events = new ArrayList<>();
        Session.KeyEvent handler = (code, down) -> events.add(down ? code : -code);
        Session.synchronizeKeys(held, copy.keys, handler);
        assertEquals(Arrays.asList(-48, 42, Command.MAX_KEY), events);
        events.clear();
        Session.synchronizeKeys(held, copy.keys, handler);
        assertEquals(Arrays.asList(42, Command.MAX_KEY), events);
        events.clear();
        update.keys.clear();
        Command allUp = transmit(update, new Command());
        assertTrue(allUp.valid);
        Session.synchronizeKeys(held, allUp.keys, handler);
        assertEquals(Arrays.asList(-42, -Command.MAX_KEY), events);
        assertTrue(held.isEmpty());
        update.keys.set(0);
        assertFalse(transmit(update, new Command()).valid);
        update.keys.clear();
        update.keys.set(Command.MAX_KEY + 1);
        assertFalse(transmit(update, new Command()).valid);
        update.keys.clear();
        update.keys.set(1, Command.MAX_PRESSED + 2);
        assertFalse(transmit(update, new Command()).valid);
    }

    @Test
    public void worldDisplayFramesKeepAllThreeCoordinatesAndPayload() {
        for (int kind : new int[] { Update.SNAPSHOT, Update.DELTA, Update.CHECKPOINT }) {
            for (int y : new int[] { 0, 255, 256, 512, 1000, 1023 }) {
                Update frame = new Update(kind, -1, 0, 42);
                frame.x = -2001;
                frame.y = y;
                frame.z = 9999;
                frame.sequence = 73;
                if (kind != Update.CHECKPOINT) frame.bytes = new byte[] { 0, 10, -1 };
                Update copy = transmit(frame, new Update());
                assertTrue(copy.valid);
                assertEquals(frame.x, copy.x);
                assertEquals(y, copy.y);
                assertEquals(frame.z, copy.z);
                assertEquals(frame.sequence, copy.sequence);
                assertArrayEquals(frame.bytes, copy.bytes);
            }
        }
    }

    @Test
    public void slowScreenAcceptsFirstSnapshotAfterRetriesThenDiscardsAGappedStream() {
        ClientDisplays.Screen screen = new ClientDisplays.Screen();
        long token = screen.requestToken();
        assertTrue(token != 0);
        assertFalse(screen.expired(200));
        assertEquals(token, screen.requestToken());
        Update initial = frame(Update.SNAPSHOT, 3, new Terminal().snapshot(0));
        initial.token = token;
        screen.receive(initial, 210);
        assertFalse(screen.expired(300));
        assertTrue(screen.expired(311));
        Update wrong = frame(Update.DELTA, 8, new byte[] { 1 });
        wrong.token = 0;
        screen.receive(wrong, 212);
        assertTrue(screen.expired(311));
        wrong.token = token;
        screen.receive(wrong, 213);
        assertFalse(screen.expired(350));
    }

    @Test
    public void readersShareSnapshotsWithoutLeakingGuiHistoryIntoTheInWorldScreen() {
        Terminal terminal = new Terminal();
        for (int i = 0; i < 80; i++) terminal.put(("line " + i + "\r\n").getBytes(StandardCharsets.UTF_8));
        Displays.Pending pending = new Displays.Pending();
        byte[] history = pending.snapshot(terminal, true);
        byte[] screen = pending.snapshot(terminal, false);
        assertTrue(history.length > screen.length);
        assertTrue(history.length <= Update.MAX_FRAME);
        assertSame(history, pending.snapshot(terminal, true));
        assertSame(screen, pending.snapshot(terminal, false));
        Terminal target = new Terminal();
        assertTrue(target.restore(screen));
        assertEquals(0, target.getScrollbackSize());
    }

    @Test
    public void parserRestoresBetweenAnsiFragmentsAndRejectsSequenceGaps() {
        Terminal server = new Terminal();
        Terminal client = new Terminal();
        ScreenDecoder decoder = new ScreenDecoder();
        server.put("ab\033[3".getBytes(StandardCharsets.UTF_8));
        decoder.accept(client, frame(Update.SNAPSHOT, 1, server.snapshot()));
        assertTrue(decoder.synchronizedScreen());
        byte[] finish = "1mX".getBytes(StandardCharsets.UTF_8);
        decoder.accept(client, frame(Update.DELTA, 2, finish));
        server.put(finish);
        assertEquals(server.getCell(2), client.getCell(2));
        assertEquals('X', Terminal.getCharacter(client.getCell(2)));
        decoder.accept(client, frame(Update.DELTA, 4, new byte[] { 'Y' }));
        assertFalse(decoder.synchronizedScreen());
        decoder.accept(client, frame(Update.DELTA, 5, new byte[] { 'Z' }));
        assertEquals(3, client.getCursorX());
        decoder.accept(client, frame(Update.SNAPSHOT, 6, server.snapshot()));
        assertTrue(decoder.synchronizedScreen());
        decoder.accept(client, frame(Update.DELTA, 7, new byte[] { 'W' }));
        assertEquals('W', Terminal.getCharacter(client.getCell(3)));
        decoder.accept(client, frame(Update.CHECKPOINT, 8, null));
        assertTrue(decoder.synchronizedScreen());
        decoder.accept(client, frame(Update.CHECKPOINT, 9, null));
        assertFalse(decoder.synchronizedScreen());
    }

    @Test
    public void scrollbackIsPagedWithoutOverwritingLiveText() {
        Terminal server = new Terminal();
        for (int i = 0; i < 180; i++) server.put(("line " + i + "\r\n").getBytes(StandardCharsets.UTF_8));
        Terminal client = new Terminal();
        assertTrue(client.restore(frame(Update.SNAPSHOT, 0, server.snapshot()).bytes));
        assertTrue(client.oldestLine() > 0);
        Command page = new Command(Command.HISTORY, 0, 1, 200);
        page.oldestLine = client.oldestLine();
        Command received = transmit(page, new Command());
        assertTrue(received.valid);
        Update reply = frame(Update.HISTORY, 0, server.historyBefore(received.oldestLine));
        client.put(new byte[] { 'Q' });
        assertTrue(client.prependHistory(reply.bytes));
        assertFalse(client.prependHistory(reply.bytes));
        assertTrue(client.oldestLine() < page.oldestLine);
        assertEquals('Q', Terminal.getCharacter(client.getCell((Terminal.HEIGHT - 1) * Terminal.WIDTH)));
        assertEquals(0, frame(Update.HISTORY, 0, server.historyBefore(Long.MAX_VALUE)).bytes.length);
    }

    @Test
    public void excessOutputBecomesSnapshotInsteadOfPartialEscapeSequence() {
        Displays.Pending pending = new Displays.Pending();
        pending.append(new byte[] { 'O' });
        pending.append(new byte[] { 'K' });
        assertArrayEquals(new byte[] { 'O', 'K' }, pending.delta());
        pending.append(new byte[Update.MAX_FRAME]);
        assertNull(pending.delta());
        Update oversize = new Update(Update.SNAPSHOT, 0, 3, 5);
        oversize.bytes = new byte[Update.MAX_FRAME + 1];
        assertFalse(transmit(oversize, new Update()).valid);
    }

    @Test
    public void dispatchIsFairAndReentrantJobsWaitForNextTick() {
        DispatchQueue queue = new DispatchQueue(3, 2);
        Object first = new Object();
        Object second = new Object();
        List<Integer> order = new ArrayList<>();
        assertTrue(queue.offer(first, () -> order.add(1)));
        assertTrue(queue.offer(first, () -> {
            order.add(2);
            assertTrue(queue.offer(first, () -> order.add(4)));
        }));
        assertFalse(queue.offer(first, () -> order.add(-1)));
        assertTrue(queue.offer(second, () -> order.add(3)));
        assertFalse(queue.offer(second, () -> order.add(-2)));
        queue.drain();
        assertEquals(Arrays.asList(1, 2, 3), order);
        queue.drain();
        assertEquals(Arrays.asList(1, 2, 3, 4), order);
    }

    @Test
    public void staleDisconnectCannotClearNewConnectionAndOldBatchDoesNotResurrect() {
        DispatchQueue queue = new DispatchQueue(6, 6);
        Object first = new Object();
        Object second = new Object();
        List<String> seen = new ArrayList<>();
        queue.connected(first, () -> seen.add("first"));
        queue.offer(null, () -> {
            queue.disconnected(first, () -> seen.add("old-reset"));
            queue.connected(second, () -> seen.add("second"));
            queue.offer(null, () -> seen.add("new-price"));
        });
        queue.offer(null, () -> seen.add("old-price"));
        queue.drain();
        assertEquals(Arrays.asList("first"), seen);
        queue.disconnected(first, () -> seen.add("stale"));
        queue.connected(second, () -> seen.add("duplicate-connect"));
        queue.drain();
        assertEquals(Arrays.asList("first", "second", "new-price"), seen);
        queue.disconnected(second, () -> seen.add("reset"));
        queue.disconnected(second, () -> seen.add("duplicate-disconnect"));
        queue.drain();
        assertEquals(Arrays.asList("first", "second", "new-price", "reset"), seen);
    }

    private static Update frame(int kind, int sequence, byte[] payload) {
        Update source = new Update(kind, 0, 1, 200);
        source.sequence = sequence;
        source.bytes = payload;
        Update copy = transmit(source, new Update());
        assertTrue(copy.valid);
        return copy;
    }

    private static <T extends IMessage> T transmit(T source, T target) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            source.toBytes(buffer);
            assertTrue(buffer.readableBytes() < 32766);
            target.fromBytes(buffer);
            return target;
        } finally {
            buffer.release();
        }
    }
}
