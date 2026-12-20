/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.serialization.serializers;

import java.util.BitSet;

import javax.annotation.Nullable;

import li.cil.ceres.api.DeserializationVisitor;
import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.SerializationVisitor;
import li.cil.ceres.api.Serializer;

public final class BitSetSerializer implements Serializer<BitSet> {

    @Override
    public void serialize(final SerializationVisitor visitor, final Class<BitSet> type, final Object value)
        throws SerializationException {
        visitor.putObject("value", long[].class, ((BitSet) value).toLongArray());
    }

    @Override
    public BitSet deserialize(final DeserializationVisitor visitor, final Class<BitSet> type,
        @Nullable final Object value) throws SerializationException {
        BitSet bitSet = (BitSet) value;
        if (!visitor.exists("value")) {
            return bitSet;
        }

        final long[] longs = (long[]) visitor.getObject("value", long[].class, null);
        if (longs == null) {
            return null;
        }

        if (bitSet == null) {
            bitSet = BitSet.valueOf(longs);
        } else {
            bitSet.clear();
            bitSet.or(BitSet.valueOf(longs));
        }

        return bitSet;
    }
}
