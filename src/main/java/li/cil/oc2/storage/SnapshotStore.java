/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.Deflater;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import com.google.common.io.ByteStreams;

import li.cil.oc2.Config;

/** Exclusive VM snapshot storage. Callers must never copy VM memory into chunk, entity or network NBT. */
public final class SnapshotStore implements Closeable {

    private static final int MAGIC = 0x4F435301; // OCS, format 1
    private static final int ARRAY_LIMIT = 128 * 1024 * 1024;
    private static final int BUFFER_SIZE = 64 * 1024;
    private final WorldBlob file;
    private final int limit;

    SnapshotStore(WorldBlob file) {
        this.file = file;
        // The largest permitted hardware layout has four RAM slots. Allow headroom for device and CPU state.
        int bank = Math.max(Config.memorySmallSize, Math.max(Config.memoryMediumSize, Config.memoryLargeSize));
        limit = Math.max(ARRAY_LIMIT, 4 * Math.min(bank, 256 << 20) + (64 << 20));
    }

    /** Only an absent reference creates a snapshot. A lost or malformed existing file is reported to the VM. */
    public static SnapshotStore open(World world, NBTTagCompound reference) throws IOException {
        String id = reference == null ? null : reference.getString("id");
        return new SnapshotStore(WorldBlob.open(WorldBlob.root(world), true, id));
    }

    public static boolean validReference(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey("id", 8)) return false;
        try {
            WorldBlob.parse(tag.getString("id"));
            return true;
        } catch (IOException invalid) {
            return false;
        }
    }

    public NBTTagCompound reference() {
        NBTTagCompound result = new NBTTagCompound();
        result.setString("id", file.id.toString());
        return result;
    }

    public void write(Writer writer) throws IOException {
        file.replace(raw -> {
            raw.writeInt(MAGIC);
            raw.writeLong(file.id.getMostSignificantBits());
            raw.writeLong(file.id.getLeastSignificantBits());
            try (GZIPOutputStream gzip = new FastGzip(raw);
                DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(new LimitedOutput(gzip, limit), BUFFER_SIZE))) {
                writer.write(out);
            }
        });
    }

    public void read(Reader reader) throws IOException {
        // Leave headroom for incompressible data and the gzip envelope. Bound the inflated size separately.
        try (DataInputStream raw = file.input(limit + 1024 * 1024)) {
            if (raw.readInt() != MAGIC || raw.readLong() != file.id.getMostSignificantBits()
                || raw.readLong() != file.id.getLeastSignificantBits()) {
                throw new IOException("Invalid OC2 snapshot header");
            }
            try (GZIPInputStream gzip = new GZIPInputStream(raw, BUFFER_SIZE);
                DataInputStream input = new DataInputStream(
                    new BufferedInputStream(ByteStreams.limit(gzip, limit), BUFFER_SIZE))) {
                reader.read(input);
                // Force the gzip trailer CRC check, even when the reader consumed the exact expected byte count.
                if (input.read() != -1 || gzip.read() != -1) throw new IOException("Invalid OC2 snapshot length");
            }
        }
    }

    public void write(byte[] data) throws IOException {
        if (data.length > ARRAY_LIMIT) throw new IOException("Use streaming API for large snapshots");
        write(out -> out.write(data));
    }

    public byte[] read() throws IOException {
        byte[][] data = new byte[1][];
        read(input -> data[0] = ByteStreams.toByteArray(ByteStreams.limit(input, ARRAY_LIMIT)));
        return data[0];
    }

    /** Call on permanent shutdown. Chunk unload only releases the lease via close(). */
    public void delete() throws IOException {
        try {
            file.delete();
        } finally {
            close();
        }
    }

    @Override
    public void close() {
        file.close();
    }

    @FunctionalInterface
    public interface Writer {

        void write(DataOutputStream output) throws IOException;
    }

    @FunctionalInterface
    public interface Reader {

        void read(DataInputStream input) throws IOException;
    }

    private static final class LimitedOutput extends OutputStream {

        private final OutputStream stream;
        private int remaining;

        LimitedOutput(OutputStream stream, int limit) {
            this.stream = stream;
            remaining = limit;
        }

        @Override
        public void write(int value) throws IOException {
            if (--remaining < 0) throw new IOException("OC2 snapshot is too large");
            stream.write(value);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            if (length > remaining) throw new IOException("OC2 snapshot is too large");
            stream.write(data, offset, length);
            remaining -= length;
        }
    }

    private static final class FastGzip extends GZIPOutputStream {

        FastGzip(OutputStream target) throws IOException {
            // Complete gzip without closing the channel owned by WorldBlob before force().
            super(new FilterOutputStream(target) {

                @Override
                public void write(byte[] data, int offset, int length) throws IOException {
                    out.write(data, offset, length);
                }

                @Override
                public void close() throws IOException {
                    flush();
                }
            }, BUFFER_SIZE);
            def.setLevel(Deflater.BEST_SPEED);
        }
    }
}
