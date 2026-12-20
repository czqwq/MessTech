/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.utils;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;

import javax.annotation.Nonnull;

public final class ByteBufferOutputStream extends OutputStream {

    private final ByteBuffer buffer;

    public ByteBufferOutputStream(final ByteBuffer buffer) {
        this.buffer = buffer.slice();
    }

    @Override
    public void write(final int b) throws IOException {
        try {
            buffer.put((byte) b);
        } catch (final BufferOverflowException e) {
            throw new IOException(e);
        }
    }

    @Override
    public void write(@Nonnull final byte[] b, final int off, final int len) throws IOException {
        try {
            buffer.put(b, off, len);
        } catch (final BufferOverflowException e) {
            throw new IOException(e);
        }
    }
}
