package com.refinedmods.refinedstorage.legacy.menu;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;

/** Length-bounded NBT codec, independent of PacketBuffer's signed short used by vanilla item stacks. */
final class MenuNbt {

    static final int REQUEST_LIMIT = 128 * 1024;
    static final int UPDATE_LIMIT = 1024 * 1024;
    private static final int MAX_DEPTH = 64;

    private MenuNbt() {}

    static int size(NBTTagCompound tag) {
        try {
            return write(tag, null, UPDATE_LIMIT);
        } catch (IOException | RuntimeException invalid) {
            return Integer.MAX_VALUE;
        }
    }

    private static int write(NBTTagCompound tag, OutputStream target, int limit) throws IOException {
        DataOutputStream output = new DataOutputStream(new OutputStream() {

            private int remaining = limit;

            @Override
            public void write(int one) throws IOException {
                if (--remaining < 0) throw new IOException("Menu payload exceeds size limit");
                if (target != null) target.write(one);
            }

            @Override
            public void write(byte[] bytes, int start, int count) throws IOException {
                if (count < 0 || count > remaining) throw new IOException("Menu payload exceeds size limit");
                remaining -= count;
                if (target != null) target.write(bytes, start, count);
            }
        });
        CompressedStreamTools.write(tag, output);
        return output.size();
    }

    static byte[] encode(NBTTagCompound payload, int limit) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        write(payload, bytes, limit);
        return bytes.toByteArray();
    }

    static byte[] pack(byte[] raw) {
        if (raw.length < 1024) return raw;
        Deflater compressor = new Deflater(Deflater.BEST_SPEED);
        try {
            compressor.setInput(raw);
            compressor.finish();
            byte[] output = new byte[raw.length];
            int length = compressor.deflate(output);
            return compressor.finished() && length < raw.length ? Arrays.copyOf(output, length) : raw;
        } finally {
            compressor.end();
        }
    }

    private static byte[] unpack(byte[] encoded, int expected) throws IOException {
        if (encoded.length == expected) return encoded;
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(encoded);
            byte[] output = new byte[expected];
            int count = inflater.inflate(output);
            if (count != expected || !inflater.finished() || inflater.getRemaining() != 0) {
                throw new IOException("Inconsistent compressed menu payload");
            }
            return output;
        } catch (DataFormatException e) {
            throw new IOException(e);
        } finally {
            inflater.end();
        }
    }

    static NBTTagCompound decode(byte[] encoded, int expected, int limit) throws IOException {
        if (expected < 4 || expected > limit || encoded.length == 0 || encoded.length > expected) {
            throw new IOException("Invalid menu payload length");
        }
        byte[] raw = unpack(encoded, expected);
        ByteBuffer data = ByteBuffer.wrap(raw);
        if (data.get() != 10 || data.getShort() != 0) throw new IOException("Expected an unnamed compound");
        check(data, 10, 0);
        if (data.hasRemaining()) throw new IOException("Unexpected trailing menu data");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(raw))) {
            return CompressedStreamTools.func_152456_a(input, new NBTSizeTracker(limit * 4L));
        }
    }

    // Forge 1.7 computes the bit count for array tags with int multiplication. Validate against the
    // actual remaining bytes before vanilla allocates anything from a wire-supplied container length.
    private static void check(ByteBuffer data, int type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Menu tag exceeds depth limit");
        switch (type) {
            case 1 -> skip(data, 1);
            case 2 -> skip(data, 2);
            case 3, 5 -> skip(data, 4);
            case 4, 6 -> skip(data, 8);
            case 7 -> skip(data, data.getInt());
            case 8 -> skip(data, data.getShort() & 65535);
            case 9 -> {
                int element = data.get();
                int count = data.getInt();
                if (count < 0 || count > data.remaining()
                    || element < 0
                    || element > 11
                    || (element == 0 && count > 0)) {
                    throw new IOException("Invalid menu list");
                }
                for (int i = 0; i < count; i++) check(data, element, depth + 1);
            }
            case 10 -> {
                int child;
                while ((child = data.get()) != 0) {
                    skip(data, data.getShort() & 65535);
                    check(data, child, depth + 1);
                }
            }
            case 11 -> skip(data, 4L * data.getInt());
            default -> throw new IOException("Unknown menu tag");
        }
    }

    private static void skip(ByteBuffer data, long count) throws IOException {
        if (count < 0 || count > data.remaining()) throw new IOException("Invalid menu tag length");
        data.position(data.position() + (int) count);
    }
}
