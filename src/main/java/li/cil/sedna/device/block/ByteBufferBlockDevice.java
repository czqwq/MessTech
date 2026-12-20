/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.device.block;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

import org.apache.commons.io.IOUtils;

import li.cil.sedna.api.device.BlockDevice;
import li.cil.sedna.utils.ByteBufferInputStream;
import li.cil.sedna.utils.ByteBufferOutputStream;
import li.cil.sedna.utils.DirectByteBufferUtils;

public class ByteBufferBlockDevice implements BlockDevice {

    private final ByteBuffer data;
    private final boolean readonly;
    private int capacity;

    public static ByteBufferBlockDevice create(final int size, final boolean readonly) {
        return new ByteBufferBlockDevice(ByteBuffer.allocate(size), readonly);
    }

    public static ByteBufferBlockDevice createFromStream(final InputStream stream, final boolean readonly)
        throws IOException {
        return new ByteBufferBlockDevice(ByteBuffer.wrap(IOUtils.toByteArray(stream)), readonly);
    }

    public static ByteBufferBlockDevice createFromFile(final File file, final boolean readonly) throws IOException {
        return createFromFile(file, file.length(), readonly);
    }

    public static ByteBufferBlockDevice createFromFile(final File file, final long length, final boolean readonly)
        throws IOException {
        return new FileByteBufferBlockDevice(new RandomAccessFile(file, readonly ? "r" : "rw"), length, readonly);
    }

    public static ByteBufferBlockDevice createFromFileChannel(final FileChannel channel, final long length,
        final boolean readonly) throws IOException {
        return new FileByteBufferBlockDevice(channel, length, readonly);
    }

    public static ByteBufferBlockDevice wrap(final ByteBuffer buffer, final boolean readonly) {
        return new ByteBufferBlockDevice(buffer, readonly);
    }

    private ByteBufferBlockDevice(final ByteBuffer data, final boolean readonly) {
        this.data = data;
        this.readonly = readonly;
        this.capacity = data.capacity();
    }

    @Override
    public void close() throws IOException {
        if (capacity == 0) return;
        capacity = 0;
        DirectByteBufferUtils.release(data);
    }

    @Override
    public boolean isReadonly() {
        return readonly;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }

    @Override
    public InputStream getInputStream(final long offset) {
        if (offset < 0 || offset > capacity) {
            throw new IllegalArgumentException();
        }

        final ByteBuffer view = data.duplicate();
        view.limit(capacity);
        view.position((int) offset);
        return new ByteBufferInputStream(view);
    }

    @Override
    public OutputStream getOutputStream(final long offset) {
        if (isReadonly()) {
            throw new UnsupportedOperationException();
        }

        if (offset < 0 || offset > capacity) {
            throw new IllegalArgumentException();
        }

        final ByteBuffer view = data.duplicate();
        view.limit(capacity);
        view.position((int) offset);
        return new ByteBufferOutputStream(view);
    }

    private static final class FileByteBufferBlockDevice extends ByteBufferBlockDevice {

        private final FileChannel channel;

        public FileByteBufferBlockDevice(final RandomAccessFile file, final long length, final boolean readonly)
            throws IOException {
            this(file.getChannel(), length, readonly);
        }

        public FileByteBufferBlockDevice(final FileChannel channel, final long length, final boolean readonly)
            throws IOException {
            super(
                channel.map(readonly ? FileChannel.MapMode.READ_ONLY : FileChannel.MapMode.READ_WRITE, 0, length),
                readonly);
            this.channel = channel;
        }

        @Override
        public void close() throws IOException {
            channel.close();
            super.close();
        }
    }
}
