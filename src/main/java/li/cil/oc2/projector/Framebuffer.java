/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Optional;

import li.cil.ceres.api.Serialized;
import li.cil.sedna.api.device.Device;
import li.cil.sedna.api.device.MemoryMappedDevice;
import li.cil.sedna.api.devicetree.DevicePropertyNames;
import li.cil.sedna.api.devicetree.DeviceTree;
import li.cil.sedna.api.devicetree.DeviceTreeProvider;
import li.cil.sedna.api.memory.MemoryMap;

/**
 * OC2's Linux/OpenOS II simple-framebuffer. Only the guest and the VM's exclusive server-side tick touch
 * the live bytes. Compression works on immutable copies, so MMIO writes need no per-pixel locking.
 */
public final class Framebuffer implements MemoryMappedDevice {

    public static final int WIDTH = 640;
    public static final int HEIGHT = 480;
    public static final int PITCH = WIDTH * 2;
    public static final int SIZE = PITCH * HEIGHT;

    // An uncompressed band still fits into a single 1.7.10 custom payload.
    public static final int BAND_HEIGHT = 16;
    public static final int BAND_COUNT = HEIGHT / BAND_HEIGHT;
    public static final int BAND_SIZE = PITCH * BAND_HEIGHT;
    private static final int ALL_BANDS = (1 << BAND_COUNT) - 1;

    @Serialized
    private final byte[] pixels = new byte[SIZE];
    private final ByteBuffer view = ByteBuffer.wrap(pixels)
        .order(ByteOrder.LITTLE_ENDIAN);
    private int dirty = ALL_BANDS;

    @Override
    public int getLength() {
        return SIZE;
    }

    private static boolean valid(int offset, int sizeLog2) {
        return sizeLog2 >= 0 && sizeLog2 <= 3 && offset >= 0 && offset <= SIZE - (1 << sizeLog2);
    }

    @Override
    public long load(int offset, int sizeLog2) {
        if (!valid(offset, sizeLog2)) return 0;
        return switch (sizeLog2) {
            case 0 -> pixels[offset];
            case 1 -> view.getShort(offset);
            case 2 -> view.getInt(offset);
            default -> view.getLong(offset);
        };
    }

    @Override
    public void store(int offset, long value, int sizeLog2) {
        if (!valid(offset, sizeLog2)) return;
        switch (sizeLog2) {
            case 0 -> {
                if (pixels[offset] == (byte) value) return;
                pixels[offset] = (byte) value;
            }
            case 1 -> {
                if (view.getShort(offset) == (short) value) return;
                view.putShort(offset, (short) value);
            }
            case 2 -> {
                if (view.getInt(offset) == (int) value) return;
                view.putInt(offset, (int) value);
            }
            default -> {
                if (view.getLong(offset) == value) return;
                view.putLong(offset, value);
            }
        }
        dirty |= 1 << (offset / BAND_SIZE);
        dirty |= 1 << ((offset + (1 << sizeLog2) - 1) / BAND_SIZE);
    }

    boolean changed() {
        return dirty != 0;
    }

    void invalidate() {
        dirty = ALL_BANDS;
    }

    byte[][] snapshot() {
        byte[][] bands = new byte[BAND_COUNT][];
        while (dirty != 0) {
            int index = Integer.numberOfTrailingZeros(dirty);
            bands[index] = Arrays.copyOfRange(pixels, index * BAND_SIZE, (index + 1) * BAND_SIZE);
            dirty &= dirty - 1;
        }
        return bands;
    }

    static final class Provider implements DeviceTreeProvider {

        @Override
        public Optional<String> getName(Device device) {
            return Optional.of("framebuffer");
        }

        @Override
        public void visit(DeviceTree node, MemoryMap memoryMap, Device device) {
            node.addProp(DevicePropertyNames.COMPATIBLE, "simple-framebuffer")
                .addProp("width", WIDTH)
                .addProp("height", HEIGHT)
                .addProp("stride", PITCH)
                .addProp("format", "r5g6b5")
                .addProp("no-map")
                .addProp(DevicePropertyNames.STATUS, "okay");
        }
    }
}
