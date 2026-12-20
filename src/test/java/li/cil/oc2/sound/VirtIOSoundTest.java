/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;

import li.cil.sedna.api.device.rtc.RealTimeCounter;
import li.cil.sedna.device.memory.ByteBufferMemory;
import li.cil.sedna.device.virtio.VirtIOSoundDevice;
import li.cil.sedna.memory.SimpleMemoryMap;

/** Drive Sedna's real control and transmit virtqueues, including the clocked hand-off to the OC2 audio sink. */
public class VirtIOSoundTest {

    private static final int CONTROL = 0x1000;
    private static final int TRANSMIT = 0x2000;
    private static final int OK = 0x8000;
    private static final int UNSUPPORTED = 0x8002;

    @Test
    public void openOsAudioAndDspDevicesReachTheServerSink() {
        for (int format : new int[] { 1, 4, 5 }) {
            for (int rate : new int[] { 11025, 22050 }) {
                Driver driver = new Driver(rate);
                int bytes = format == 5 ? 64 : 32;
                assertEquals(OK, driver.params(format, rate == 11025 ? 2 : 4, bytes));
                assertEquals(OK, driver.command(0x102)); // PREPARE
                assertEquals(OK, driver.command(0x104)); // START
                byte[] expected = new byte[32];
                ByteBuffer period = driver.request(TRANSMIT);
                period.putInt(0);
                for (int i = 0; i < 32; i++) {
                    int sample = (i - 16) * 2048;
                    expected[i] = MuLaw.encode(sample);
                    if (format == 1) period.put(expected[i]);
                    else if (format == 4) period.put((byte) (128 + (sample >> 8)));
                    else period.putShort((short) sample);
                }
                driver.submit(TRANSMIT, bytes + 4);
                driver.now = 31;
                driver.device.step(1);
                assertNull(driver.stream.poll());
                driver.now = 32;
                driver.device.step(1);
                assertEquals(OK, driver.response(TRANSMIT));
                SoundStream.Frame frame = driver.stream.poll();
                assertEquals(rate, frame.rate);
                assertArrayEquals(expected, frame.data);
                assertEquals(OK, driver.command(0x105)); // STOP
                assertEquals(OK, driver.command(0x103)); // RELEASE
            }
        }
    }

    @Test
    public void rejectsUnknownFormatsAndIncompleteSamplesBeforeStartingPlayback() {
        Driver driver = new Driver(11025);
        assertEquals(UNSUPPORTED, driver.params(5, 2, 33));
        assertEquals(UNSUPPORTED, driver.params(5 + 64, 2, 64));
        assertEquals(UNSUPPORTED, driver.params(5, 0, 64));
        assertEquals(OK, driver.params(5, 2, 64));
        assertEquals(OK, driver.command(0x102));
        assertEquals(OK, driver.command(0x104));
    }

    private static final class Driver implements RealTimeCounter {

        private final ByteBuffer ram = ByteBuffer.allocate(0x3000)
            .order(ByteOrder.LITTLE_ENDIAN);
        private final SoundStream stream = new SoundStream(() -> 0);
        private final VirtIOSoundDevice device;
        private final int rate;
        private long now;

        Driver(int rate) {
            this.rate = rate;
            SimpleMemoryMap memory = new SimpleMemoryMap();
            assertTrue(memory.addDevice(0, new ByteBufferMemory(ram.capacity(), ram.duplicate())));
            device = new VirtIOSoundDevice(memory, stream, this);
            assertEquals(25, device.load(8, 2));
            device.store(0x70, 0, 2); // RESET
            device.store(0x70, 1, 2); // ACKNOWLEDGE
            device.store(0x70, 3, 2); // DRIVER
            device.store(0x24, 1, 2); // DRIVER_FEATURES_SEL
            device.store(0x20, 1, 2); // VERSION_1
            device.store(0x70, 11, 2); // FEATURES_OK
            configure(0, CONTROL);
            configure(2, TRANSMIT);
            device.store(0x70, 15, 2); // DRIVER_OK
            assertEquals(15, device.load(0x70, 2));
        }

        private void configure(int queue, int base) {
            device.store(0x30, queue, 2);
            device.store(0x38, 2, 2);
            device.store(0x80, base, 2);
            device.store(0x90, base + 0x100, 2);
            device.store(0xA0, base + 0x200, 2);
            device.store(0x44, 1, 2);
        }

        private ByteBuffer request(int base) {
            ByteBuffer input = ram.duplicate()
                .order(ByteOrder.LITTLE_ENDIAN);
            input.position(base + 0x300);
            return input;
        }

        private void submit(int base, int length) {
            // Chain descriptor zero (read) to one (write), then advance the available index.
            ram.putLong(base, base + 0x300)
                .putInt(base + 8, length);
            ram.putShort(base + 12, (short) 1)
                .putShort(base + 14, (short) 1);
            ram.putLong(base + 16, base + 0x400)
                .putInt(base + 24, 8);
            ram.putShort(base + 28, (short) 2);
            ram.putShort(base + 0x102, (short) (ram.getShort(base + 0x102) + 1));
            ram.putInt(base + 0x400, 0);
            device.store(0x50, base == CONTROL ? 0 : 2, 2);
        }

        private int response(int base) {
            assertEquals(ram.getShort(base + 0x102), ram.getShort(base + 0x202));
            return ram.getInt(base + 0x400);
        }

        int params(int format, int rate, int bytes) {
            request(CONTROL).putInt(0x101)
                .putInt(0)
                .putInt(2 * bytes)
                .putInt(bytes)
                .putInt(0)
                .put((byte) 1)
                .put((byte) format)
                .put((byte) rate)
                .put((byte) 0);
            submit(CONTROL, 24);
            return response(CONTROL);
        }

        int command(int code) {
            request(CONTROL).putInt(code)
                .putInt(0);
            submit(CONTROL, 8);
            return response(CONTROL);
        }

        @Override
        public long getTime() {
            return now;
        }

        @Override
        public int getFrequency() {
            return rate;
        }
    }
}
