/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.common.io.ByteStreams;

import li.cil.sedna.fs.FileSystemStats;

/** Counts actual decompressed bytes, including rejected layers. ZIP entry names never resolve to host paths. */
final class LayerReader {

    private static final int MAX_FILE_SIZE = 4 * 1024 * 1024;
    private static final int MAX_DEPTH = 32;
    private final byte[] buffer = new byte[8192];
    private long compressed = 32L * 1024 * 1024;
    private int uncompressed = 16 * 1024 * 1024;
    private int entries = 4096;

    Map<String, byte[]> readPack(Path pack) throws IOException {
        try (SeekableByteChannel channel = Files.newByteChannel(pack, StandardOpenOption.READ, NOFOLLOW_LINKS)) {
            long length = channel.size();
            if (length > compressed) throw new IOException("OC2 file system archive budget exceeded");
            compressed -= length;
            int count = archiveEntries(channel, length);
            channel.position(0);
            return readArchive(ByteStreams.limit(Channels.newInputStream(channel), length), count);
        }
    }

    // ZipInputStream stops at the last complete local entry, even for an archive still being copied.
    // Require a complete end-of-central-directory record on the same handle before publishing that layer.
    private static int archiveEntries(SeekableByteChannel channel, long length) throws IOException {
        int size = (int) Math.min(length, ZipEntry.ENDHDR + 0xFFFF);
        ByteBuffer tail = ByteBuffer.allocate(size)
            .order(ByteOrder.LITTLE_ENDIAN);
        channel.position(length - size);
        while (tail.hasRemaining()) {
            if (channel.read(tail) < 0) throw new IOException("Incomplete OC2 file system archive");
        }
        for (int i = size - ZipEntry.ENDHDR; i >= 0; --i) {
            if (tail.getInt(i) != ZipEntry.ENDSIG
                || i + ZipEntry.ENDHDR + (tail.getShort(i + ZipEntry.ENDCOM) & 0xFFFF) != size) {
                continue;
            }
            int count = tail.getShort(i + ZipEntry.ENDTOT) & 0xFFFF;
            long directory = Integer.toUnsignedLong(tail.getInt(i + ZipEntry.ENDOFF));
            long bytes = Integer.toUnsignedLong(tail.getInt(i + ZipEntry.ENDSIZ));
            if (tail.getInt(i + 4) == 0 && (tail.getShort(i + ZipEntry.ENDSUB) & 0xFFFF) == count
                && directory + bytes <= length - size + i
                && bytes >= (long) count * ZipEntry.CENHDR) return count;
        }
        throw new IOException("Missing or invalid OC2 file system archive directory");
    }

    Map<String, byte[]> readArchive(InputStream input) throws IOException {
        return readArchive(input, -1);
    }

    private Map<String, byte[]> readArchive(InputStream input, int expectedEntries) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        int count = 0;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ++count;
                String name = entry.getName();
                if (entry.isDirectory()) name = name.substring(0, name.length() - 1);
                append(files, name, entry.isDirectory(), zip);
            }
        }
        if (expectedEntries >= 0 && count != expectedEntries) throw new IOException("Incomplete OC2 file system layer");
        return files;
    }

    Map<String, byte[]> readResources(Path root) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root, MAX_DEPTH)) {
            Iterator<Path> iterator = paths.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (!BuiltinFileSystem.safeFile(path)) continue;
                String name = root.relativize(path)
                    .toString()
                    .replace(File.separatorChar, '/');
                if (name.endsWith(".pyc") || name.endsWith(".pyo") || name.contains("__pycache__/")) continue;
                try (InputStream file = Files.newInputStream(path, NOFOLLOW_LINKS)) {
                    append(files, name, false, file);
                }
            }
        }
        return files;
    }

    private void append(Map<String, byte[]> files, String name, boolean directory, InputStream input)
        throws IOException {
        if (name.length() > 1024 || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0 || name.indexOf(0) >= 0) {
            throw new IOException("Invalid OC2 file system path");
        }
        claimEntry();
        if (directory && input.read() != -1) throw new IOException("OC2 directory has file data");
        // Some archivers prefix every entry with the current directory and include the root itself.
        while (name.startsWith("./")) name = name.substring(2);
        if (directory && ".".equals(name)) return;
        String[] parts = name.split("/", -1);
        if (parts.length > MAX_DEPTH) throw new IOException("OC2 file system path is too deep");
        int end = -1;
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)
                || "..".equals(part)
                || part.getBytes(StandardCharsets.UTF_8).length > FileSystemStats.MAX_NAME_BYTES) {
                throw new IOException("Invalid OC2 file system name");
            }
            end += part.length() + 1;
            String prefix = name.substring(0, end);
            if (files.get(prefix) != null) throw new IOException("Conflicting OC2 file system entries");
            // Count implicit directories too. A ZIP can otherwise hide many nodes behind a single header.
            if (end < name.length() && !files.containsKey(prefix)) {
                claimEntry();
                files.put(prefix, null);
            }
        }

        if (directory) {
            files.put(name, null);
            return;
        }
        if (files.containsKey(name)) throw new IOException("OC2 file conflicts with a directory");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int count;
        while ((count = input.read(buffer)) != -1) {
            uncompressed -= count;
            if (uncompressed < 0 || bytes.size() + count > MAX_FILE_SIZE) {
                throw new IOException("OC2 file system size limit exceeded");
            }
            bytes.write(buffer, 0, count);
        }
        files.put(name, bytes.toByteArray());
    }

    private void claimEntry() throws IOException {
        if (--entries < 0) throw new IOException("OC2 file system entry budget exceeded");
    }
}
