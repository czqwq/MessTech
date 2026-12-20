/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.DeflaterOutputStream;

import org.junit.Test;

import li.cil.ceres.BinarySerialization;
import li.cil.sedna.Sedna;
import li.cil.sedna.api.devicetree.DeviceTree;
import li.cil.sedna.devicetree.DeviceTreeRegistry;
import li.cil.sedna.memory.SimpleMemoryMap;

public class FramebufferTest {

    @Test
    public void crossBandStoreMarksBothRowsAndUsesGuestByteOrder() {
        Framebuffer fb = new Framebuffer();
        assertEquals(614400, fb.getLength());
        for (byte[] band : fb.snapshot()) assertEquals(20480, band.length);
        assertFalse(fb.changed());
        int offset = Framebuffer.BAND_SIZE - 2;
        long value = 0x1122334455667788L;
        fb.store(offset, value, 3);
        assertEquals(value, fb.load(offset, 3));
        assertEquals(0x7788, fb.load(offset, 1));
        assertEquals(0x33445566, fb.load(offset + 2, 2));
        byte[][] changed = fb.snapshot();
        assertEquals((byte) 0x88, changed[0][offset]);
        assertEquals(0x66, changed[1][0]);
        for (int i = 2; i < changed.length; i++) assertNull(changed[i]);
        fb.store(offset, value, 3);
        fb.store(-1, value, 3);
        fb.store(fb.getLength() - 3, value, 2);
        fb.store(0, value, 4);
        assertFalse(fb.changed());
        assertEquals(0, fb.load(fb.getLength(), 0));
        fb.store(offset, 0, 3);
        assertEquals(0x66, changed[1][0]);
    }

    @Test
    public void ceresRestoresInPlaceAndNextClientSeesEveryBand() {
        Framebuffer src = new Framebuffer();
        src.store(0, 0xf800, 1);
        src.store(Framebuffer.SIZE - 2, 0x07e0, 1);
        Framebuffer restored = new Framebuffer();
        assertSame(restored, BinarySerialization.deserialize(BinarySerialization.serialize(src), restored));
        assertEquals(0xf800, restored.load(0, 1) & 0xffff);
        assertEquals(0x07e0, restored.load(Framebuffer.SIZE - 2, 1));
        byte[][] all = restored.snapshot();
        assertEquals((byte) 0xf8, all[0][1]);
        for (byte[] band : all) assertNotNull(band);
        restored.store(2, 0x1f, 1);
        assertEquals(0x1f, restored.snapshot()[0][2]);
    }

    @Test
    public void deviceTreeAndGuestMapUseTheSameFramebuffer() throws Exception {
        Sedna.initialize();
        DeviceTreeRegistry.putProvider(Framebuffer.class, new Framebuffer.Provider());
        Framebuffer fb = new Framebuffer();
        SimpleMemoryMap memory = new SimpleMemoryMap();
        assertTrue(memory.addDevice(0x30000000L, fb));
        DeviceTree root = DeviceTreeRegistry.create(memory);
        assertNotNull(DeviceTreeRegistry.visit(root, memory, fb));
        String tree = root.toString();
        assertTrue(tree, tree.contains("framebuffer@30000000"));
        assertTrue(tree, tree.contains("simple-framebuffer"));
        assertTrue(tree, tree.contains("r5g6b5"));
        assertTrue(tree, tree.contains("stride"));
        memory.store(0x30000000L + Framebuffer.PITCH, 0x1f, 1);
        assertEquals(0x1f, fb.load(Framebuffer.PITCH, 1));
    }

    @Test
    public void bandsSupportCompressedAndRawDataAndRejectMalformedStreams() throws IOException {
        byte[] noisy = new byte[Framebuffer.BAND_SIZE];
        new Random(0x2ace).nextBytes(noisy);
        byte[] flat = new byte[Framebuffer.BAND_SIZE];
        Arrays.fill(flat, (byte) 0xff);
        byte[][] compressed = PixelBands.encode(new byte[][] { noisy, null, flat });
        assertSame(noisy, compressed[0]);
        assertNull(compressed[1]);
        assertTrue(compressed[2].length < flat.length);
        assertArrayEquals(noisy, PixelBands.decode(compressed[0]));
        assertArrayEquals(flat, PixelBands.decode(compressed[2]));
        assertNull(PixelBands.decode(null));
        assertNull(PixelBands.decode(new byte[0]));
        assertNull(PixelBands.decode(new byte[flat.length + 1]));
        assertNull(PixelBands.decode(Arrays.copyOf(compressed[2], compressed[2].length - 1)));
        assertNull(PixelBands.decode(Arrays.copyOf(compressed[2], compressed[2].length + 1)));
        for (int size : new int[] { flat.length - 1, flat.length + 1 }) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            try (DeflaterOutputStream out = new DeflaterOutputStream(data)) {
                out.write(new byte[size]);
            }
            assertNull(PixelBands.decode(data.toByteArray()));
        }
    }
}
