/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;

import li.cil.sedna.p9.FileSystemFileMap;
import li.cil.sedna.p9.P9Server;

/** Exercise messages as sent by a guest, including path changes on a single fid. */
public class BuiltinProtocolTest {

    private static final byte[] CONTENTS = { 0, (byte) 255, 17 };
    private final ReadOnlyFileSystem tree;

    public BuiltinProtocolTest() {
        Map<String, byte[]> files = new TreeMap<>();
        files.put("bin/一.lua", CONTENTS);
        files.put("bin/二.lua", new byte[0]);
        files.put("bin/三.lua", new byte[0]);
        tree = new ReadOnlyFileSystem(Collections.singletonList(files));
    }

    @Test
    public void successfulInPlaceWalkCommitsOnlyAfterTheLastComponent() throws IOException {
        P9Server server = mount();
        assertEquals(1, send(server, walk(1, 1, "bin", "missing"), 111).getShort());
        assertEquals(2, send(server, walk(1, 1, "bin", "一.lua"), 111).getShort());
        assertEquals(20, send(server, walk(1, 1, "not-a-directory"), 7).getInt());
        assertEquals(20, send(server, open(1, 0x10000), 7).getInt());
        send(server, open(1, 0), 13);
        assertArrayEquals(CONTENTS, read(server, 1));
    }

    @Test
    public void eachMachineHasItsOwnFidsAndRejectedWritesLeaveTheReadHandleIntact() throws IOException {
        P9Server first = mount();
        P9Server second = mount();
        send(first, walk(1, 2, "bin", "一.lua"), 111);
        send(second, walk(1, 2, "bin", "二.lua"), 111);
        send(first, open(2, 0), 13);
        send(second, open(2, 0), 13);
        // EACCES, including O_TRUNC without an explicit O_WRONLY.
        for (int flags : new int[] { 1, 2, 0x200, 0x201 }) {
            assertEquals(13, send(first, open(2, flags), 7).getInt());
        }
        assertEquals(
            13,
            send(
                first,
                request(118).putInt(2)
                    .putLong(0)
                    .putInt(1)
                    .put((byte) 1),
                7).getInt());
        assertArrayEquals(CONTENTS, read(first, 2));
        first.reset();
        assertArrayEquals(new byte[0], read(second, 2));
        send(second, walk(1, 2, "bin"), 7);
        assertArrayEquals(new byte[0], read(second, 2));
    }

    @Test
    public void utf8DirectoryPagesContinueAtTheReturnedOffset() throws IOException {
        P9Server server = mount();
        send(server, walk(1, 1, "bin"), 111);
        send(server, open(1, 0x10000), 13);
        List<String> names = new ArrayList<>();
        long offset = 0;
        // Each UTF-8 name uses seven bytes in addition to the 24-byte directory record.
        for (int i = 0; i < 4; ++i) {
            ByteBuffer reply = send(
                server,
                request(40).putInt(1)
                    .putLong(offset)
                    .putInt(31),
                41);
            assertEquals(reply.getInt(), reply.remaining());
            if (!reply.hasRemaining()) break;
            reply.position(reply.position() + 13);
            long nextOffset = reply.getLong();
            assertTrue(nextOffset > offset);
            offset = nextOffset;
            assertEquals(8, reply.get());
            byte[] name = new byte[reply.getShort()];
            reply.get(name);
            names.add(new String(name, UTF_8));
            assertEquals(0, reply.remaining());
        }
        assertEquals(Arrays.asList("一.lua", "三.lua", "二.lua"), names);
    }

    private P9Server mount() throws IOException {
        P9Server server = new P9Server(tree, new FileSystemFileMap());
        send(
            server,
            request(104).putInt(1)
                .putInt(-1)
                .putShort((short) 0)
                .putShort((short) 0)
                .putInt(0),
            105);
        return server;
    }

    private static ByteBuffer open(int fid, int flags) {
        return request(12).putInt(fid)
            .putInt(flags);
    }

    private static ByteBuffer walk(int fid, int newFid, String... names) {
        ByteBuffer request = request(110).putInt(fid)
            .putInt(newFid)
            .putShort((short) names.length);
        for (String name : names) {
            byte[] bytes = name.getBytes(UTF_8);
            request.putShort((short) bytes.length)
                .put(bytes);
        }
        return request;
    }

    private static byte[] read(P9Server server, int fid) throws IOException {
        ByteBuffer reply = send(
            server,
            request(116).putInt(fid)
                .putLong(0)
                .putInt(64),
            117);
        byte[] bytes = new byte[reply.getInt()];
        reply.get(bytes);
        return bytes;
    }

    private static ByteBuffer request(int type) {
        return ByteBuffer.allocate(512)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0)
            .put((byte) type)
            .putShort((short) 97);
    }

    private static ByteBuffer send(P9Server server, ByteBuffer request, int type) throws IOException {
        request.putInt(0, request.position());
        request.flip();
        ByteBuffer response = server.handleRequest(request);
        assertEquals(response.remaining(), response.getInt());
        assertEquals(type, response.get() & 255);
        assertEquals(97, response.getShort());
        return response;
    }
}
