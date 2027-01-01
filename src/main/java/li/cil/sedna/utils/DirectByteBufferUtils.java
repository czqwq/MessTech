/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.utils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.Buffer;
import java.nio.ByteBuffer;

import sun.misc.Unsafe;

public final class DirectByteBufferUtils {

    private static final Unsafe UNSAFE = UnsafeGetter.get();
    private static final Method INVOKE_CLEANER = findCleaner();

    private static Method findCleaner() {
        try {
            return Unsafe.class.getMethod("invokeCleaner", ByteBuffer.class);
        } catch (final ReflectiveOperationException | SecurityException ignored) {
            return null;
        }
    }

    public static void release(final ByteBuffer buffer) {
        if (!buffer.isDirect()) return;
        try {
            if (INVOKE_CLEANER != null && UNSAFE != null) {
                INVOKE_CLEANER.invoke(UNSAFE, buffer);
            } else {
                // Java 8. Close mapped files before a world is unloaded or a disk is removed on Windows.
                // Access the public interface; the concrete DirectByteBuffer class is package-private.
                final Object cleaner = Class.forName("sun.nio.ch.DirectBuffer")
                    .getMethod("cleaner")
                    .invoke(buffer);
                if (cleaner != null) {
                    cleaner.getClass()
                        .getMethod("clean")
                        .invoke(cleaner);
                }
            }
        } catch (final ReflectiveOperationException | RuntimeException ignored) {
            // Sliced buffers and runtimes without access to the direct buffer cleaner rely on GC.
        }
    }

    @SuppressWarnings("removal")
    public static long getAddress(final ByteBuffer buffer) {
        if (UNSAFE == null || !buffer.isDirect()) {
            return 0;
        }
        try {
            final Field addressField = Buffer.class.getDeclaredField("address");
            return UNSAFE.getLong(buffer, UNSAFE.objectFieldOffset(addressField));
        } catch (final Throwable e) {
            return 0;
        }
    }
}
