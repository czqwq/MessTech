package li.cil.oc2.net;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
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
