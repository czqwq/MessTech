/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.utils;

import java.lang.reflect.Field;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import sun.misc.Unsafe;

public final class UnsafeGetter {

    private static final Logger LOGGER = LogManager.getLogger(UnsafeGetter.class);
    private static final Unsafe UNSAFE;

    static {
        Unsafe instance = null;
        final Field field;
        try {
            field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            instance = (Unsafe) field.get(null);
        } catch (final ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Direct memory access unavailable, using ByteBuffer", e);
        }

        UNSAFE = instance;
    }

    public static Unsafe get() {
        return UNSAFE;
    }
}
