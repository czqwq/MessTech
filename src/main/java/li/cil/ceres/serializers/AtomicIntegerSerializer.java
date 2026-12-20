/* SPDX-License-Identifier: MIT */
/* Ceres 0.0.7, see META-INF/oc2/LICENSE-ceres.txt. */

package li.cil.ceres.serializers;

import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nullable;

import li.cil.ceres.api.DeserializationVisitor;
import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.SerializationVisitor;
import li.cil.ceres.api.Serializer;

public final class AtomicIntegerSerializer implements Serializer<AtomicInteger> {

    public static final AtomicIntegerSerializer INSTANCE = new AtomicIntegerSerializer();

    @Override
    public void serialize(final SerializationVisitor visitor, final Class<AtomicInteger> type, final Object value)
        throws SerializationException {
        visitor.putInt("value", ((AtomicInteger) value).get());
    }

    @Override
    public AtomicInteger deserialize(final DeserializationVisitor visitor, final Class<AtomicInteger> type,
        @Nullable final Object value) throws SerializationException {
        AtomicInteger typedValue = (AtomicInteger) value;
        if (visitor.exists("value")) {
            if (typedValue == null) {
                typedValue = new AtomicInteger();
            }
            typedValue.set(visitor.getInt("value"));
        }
        return typedValue;
    }
}
