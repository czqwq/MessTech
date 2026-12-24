/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class ProjectorNetworkTest {

    private static ByteBuf header() {
        return Unpooled.buffer()
            .writeInt(-1)
            .writeInt(-123)
            .writeInt(64)
            .writeInt(456)
            .writeLong(12345678);
    }

    private static ByteBuf revisions(ByteBuf buf) {
        for (int i = 0; i < Framebuffer.BAND_COUNT; i++) buf.writeInt(i + 1);
        return buf;
    }

    @Test
    public void bothWatchFormatsAndMaximumSizedBandsRoundTrip() {
        for (int flags : new int[] { 0, 0x80, 0xc0 }) {
            ByteBuf watch = header();
            if (flags != 0) watch.writeByte(0x80);
            revisions(watch);
            ProjectorNetwork.Watch request = new ProjectorNetwork.Watch();
            request.fromBytes(watch.duplicate());
            ByteBuf result = Unpooled.buffer();
            request.toBytes(result);
            assertEquals(watch, result);
            ByteBuf wire = header().writeByte(flags | 29)
                .writeInt(30);
            if ((flags & 0x40) != 0) revisions(wire);
            wire.writeZero(Framebuffer.BAND_SIZE);
            assertTrue(wire.readableBytes() + 1 < 32767);
            ProjectorNetwork.Band response = new ProjectorNetwork.Band();
            response.fromBytes(wire.duplicate());
            result.clear();
            response.toBytes(result);
            assertEquals(wire, result);
        }
    }

    @Test
    public void invalidPacketsAreDiscardedBeforeConsultingTheWorldOrConnection() {
        ProjectorNetwork.Watch watch = new ProjectorNetwork.Watch();
        watch.fromBytes(revisions(header().writeByte(0x7f)));
        assertNull(watch.onMessage(watch, null));
        ProjectorNetwork.Band band = new ProjectorNetwork.Band();
        for (ByteBuf invalid : new ByteBuf[] { header(), header().writeByte(30)
            .writeInt(1)
            .writeByte(1),
            header().writeByte(0)
                .writeInt(0)
                .writeByte(1),
            header().writeByte(1)
                .writeInt(1)
                .writeZero(Framebuffer.BAND_SIZE + 1),
            revisions(
                header().writeByte(0x40)
                    .writeInt(1)).writeByte(1),
            revisions(
                header().writeByte(0xc0)
                    .writeInt(2)).writeByte(1),
            header().writeByte(0xc0)
                .writeInt(1)
                .writeInt(1)
                .writeByte(1) }) {
            band.fromBytes(invalid);
            assertNull(band.onMessage(band, null));
        }
    }
}
