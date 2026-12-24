package li.cil.oc2.filecard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import li.cil.oc2.filecard.TransferPacket.Op;

public class FileCardTest {

    @Test
    public void guestPathsBecomeLocalNamesOnly() {
        assertEquals("hello.lua", TransferPacket.basename("/home/scripts/hello.lua"));
        assertTrue(TransferPacket.validName("程序 01.lua"));
        assertTrue(TransferPacket.validName("【测试】程序（副本）.lua"));
        assertTrue(TransferPacket.validName("测".repeat(64)));
        assertTrue(TransferPacket.validName("x".repeat(96)));
        for (String invalid : new String[] { "", ".", "..", ".profile", "../secret", "a\\b", "s:stream", "file.",
            "foo ", "CON.txt", "aux", "LPT2.dat", "desktop.INI", "mouse.LNk", "a\nb", "a\u202eb" }) {
            assertFalse(invalid, TransferPacket.validName(invalid));
        }
        assertFalse(TransferPacket.validName("x".repeat(97)));
        assertFalse(TransferPacket.validName("测".repeat(65)));
    }

    @Test
    public void exportLimitAndCancellationReleaseTheDevice() {
        FileCard card = new FileCard(null, 1, null);
        try {
            assertThrows(IllegalStateException.class, () -> card.writeExportFile(new byte[0]));
            card.beginExportFile("/tmp/data");
            assertThrows(IllegalStateException.class, card::requestImportFile);
            card.writeExportFile(new byte[FileCard.MAX_SIZE]);
            assertThrows(IllegalArgumentException.class, () -> card.writeExportFile(new byte[1]));
            card.beginExportFile("data");
            card.reset();
            assertThrows(IllegalStateException.class, card::finishExportFile);
            assertThrows(IllegalArgumentException.class, () -> card.beginExportFile("/"));
        } finally {
            card.reset();
        }
    }

    @Test
    public void bothDirectionsHandleZeroLengthShortAndFullTransfers() {
        for (int length : new int[] { 0, 1, TransferPacket.CHUNK + 1, FileCard.MAX_SIZE }) {
            byte[] data = new byte[length];
            new Random(91).nextBytes(data);
            for (boolean server : new boolean[] { true, false }) {
                Op op = server ? Op.START_UPLOAD : Op.OFFER_DOWNLOAD;
                TransferPacket header = transmit(server, op, length, "工作.lua", null);
                assertEquals(op, header.op());
                assertEquals(length, header.value());
                assertEquals("工作.lua", header.name());
                assertEquals(91, header.window());
                assertTrue(header.belongsTo(91, -73L));
                assertFalse(header.belongsTo(91, 73L));
                assertFalse(header.belongsTo(90, -73L));
                assertFalse(header.belongsTo(91, 0));
                assertEquals(1234L, header.token());
                int offset = 0;
                byte[] received = new byte[length];
                do {
                    TransferPacket packet = transmit(server, Op.DATA, offset, "", TransferPacket.chunk(data, offset));
                    assertTrue(packet.chunkAt(offset, length));
                    assertFalse(packet.chunkAt(offset + 1, length));
                    System.arraycopy(packet.bytes(), 0, received, offset, packet.bytes().length);
                    offset += packet.bytes().length;
                } while (offset < length);
                assertArrayEquals(data, received);
            }
        }
    }

    @Test
    public void rejectBadSizesWrongDirectionAndFragmentGaps() {
        assertNull(transmit(true, Op.OFFER_DOWNLOAD, 30, "safe", null).op());
        assertNull(transmit(false, Op.START_UPLOAD, 30, "safe", null).op());
        assertNull(transmit(true, Op.START_UPLOAD, FileCard.MAX_SIZE + 1, "safe", null).op());
        assertNull(transmit(true, Op.START_UPLOAD, -1, "safe", null).op());
        assertNull(transmit(true, Op.START_UPLOAD, 30, "a/b", null).op());
        assertNull(transmit(false, Op.CANCEL, 0, "", new byte[1]).op());
        assertNull(transmit(true, Op.DATA, FileCard.MAX_SIZE, "", new byte[1]).op());
        assertNull(transmit(true, Op.DATA, 0, "", new byte[TransferPacket.CHUNK + 1]).op());
        assertFalse(transmit(true, Op.DATA, 0, "", new byte[1]).chunkAt(0, 2));
        assertFalse(transmit(true, Op.DATA, 1, "", new byte[2]).chunkAt(0, 3));
    }

    @Test
    public void rejectStaleFormatsMissingIdsAndTruncatedHeaders() {
        TransferPacket source = new TransferPacket.Clientbound();
        TransferPacket target = new TransferPacket.Serverbound();
        ByteBuf buffer = Unpooled.buffer();
        try {
            source.set(Op.NEXT, 91, -73L, 1234L, 0, "", null);
            source.toBytes(buffer);
            int size = buffer.readableBytes();
            for (int length = 0; length < size; length++) {
                target.fromBytes(buffer.slice(0, length));
                assertNull(target.op());
            }
            target.fromBytes(buffer.duplicate());
            assertEquals(Op.NEXT, target.op());
            buffer.setByte(0, Op.NEXT.ordinal());
            target.fromBytes(buffer.duplicate());
            assertNull(target.op());
            for (int i = 0; i < 2; i++) {
                source.set(Op.NEXT, 91, i == 0 ? 0 : -73L, i == 1 ? 0 : 1234L, 0, "", null);
                source.toBytes(buffer.clear());
                target.fromBytes(buffer.duplicate());
                assertNull(target.op());
            }
        } finally {
            buffer.release();
        }
    }

    private static TransferPacket transmit(boolean server, Op op, int value, String name, byte[] payload) {
        TransferPacket source = new TransferPacket.Clientbound();
        source.set(op, 91, -73L, 1234L, value, name, payload);
        TransferPacket target = server ? new TransferPacket.Serverbound() : new TransferPacket.Clientbound();
        ByteBuf buffer = Unpooled.buffer();
        try {
            source.toBytes(buffer);
            target.fromBytes(buffer);
            return target;
        } finally {
            buffer.release();
        }
    }
}
