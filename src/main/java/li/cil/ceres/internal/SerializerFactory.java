/* SPDX-License-Identifier: MIT */
/* Ceres 0.0.7, see META-INF/oc2/LICENSE-ceres.txt. */

package li.cil.ceres.internal;

import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.Serializer;

public final class SerializerFactory {

    // The Forge 1.7.10 runtime can be Java 8. Ceres' ASM backend requires hidden nestmate classes.
    public static <T> Serializer<T> generateSerializer(final Class<T> type) throws SerializationException {
        return ReflectionSerializer.generateSerializer(type);
    }
}
