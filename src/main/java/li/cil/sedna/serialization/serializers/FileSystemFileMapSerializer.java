/* SPDX-License-Identifier: MIT */
/* Sedna 5.4.1, see META-INF/oc2/LICENSE-sedna.txt. */

package li.cil.sedna.serialization.serializers;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import li.cil.ceres.api.DeserializationVisitor;
import li.cil.ceres.api.SerializationException;
import li.cil.ceres.api.SerializationVisitor;
import li.cil.ceres.api.Serializer;
import li.cil.sedna.p9.FileSystemFile;
import li.cil.sedna.p9.FileSystemFileMap;
import li.cil.sedna.p9.P9Server;

public final class FileSystemFileMapSerializer implements Serializer<FileSystemFileMap> {

    @Override
    public void serialize(final SerializationVisitor visitor, final Class<FileSystemFileMap> type, final Object value)
        throws SerializationException {
        final FileSystemFileMap map = (FileSystemFileMap) value;
        final int[] keys = new int[map.size()];
        final FileSystemFile[] values = new FileSystemFile[map.size()];
        int i = 0;
        for (final Int2ObjectMap.Entry<FileSystemFile> entry : map.int2ObjectEntrySet()) {
            keys[i] = entry.getIntKey();
            values[i] = entry.getValue();
            i++;
        }
        visitor.putObject("keys", int[].class, keys);
        visitor.putObject("values", FileSystemFile[].class, values);
    }

    @Override
    public FileSystemFileMap deserialize(final DeserializationVisitor visitor, final Class<FileSystemFileMap> type,
        @Nullable final Object value) throws SerializationException {
        FileSystemFileMap map = (FileSystemFileMap) value;
        if (visitor.exists("keys") && visitor.exists("values")) {
            if (map == null) {
                map = new FileSystemFileMap();
            }
            final int[] keys = (int[]) visitor.getBoundedArray("keys", int[].class, null, P9Server.MAX_FIDS);
            final FileSystemFile[] values = (FileSystemFile[]) visitor
                .getBoundedArray("values", FileSystemFile[].class, null, P9Server.MAX_FIDS);
            if (keys == null || values == null || keys.length != values.length) {
                throw new SerializationException("Invalid 9P fid table size.");
            }
            final FileSystemFileMap restored = new FileSystemFileMap();
            int openCount = 0;
            for (int i = 0; i < keys.length; i++) {
                final FileSystemFile file = values[i];
                if (file == null || file.id != keys[i]
                    || file.pathParts == null
                    || restored.put(keys[i], file) != null) {
                    throw new SerializationException("Invalid 9P fid table entry.");
                }
                if (file.isOpen() && ++openCount > P9Server.MAX_OPEN_FILES) {
                    throw new SerializationException("Too many open 9P files in saved state.");
                }
            }
            for (final FileSystemFile old : map.values()) old.close();
            map.clear();
            map.putAll(restored);
        }
        return map;
    }
}
