/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import li.cil.oc2.Config;
import li.cil.oc2.vm.MountContext;

/**
 * An exclusive lease on a single world-local file. No path component is taken from a guest or an item.
 * Media and VM snapshots have disjoint namespaces, even if a player copies a valid UUID between the two.
 */
final class WorldBlob implements Closeable {

    private static final String SUFFIX = ".oc2";
    private static final String DELTA_SUFFIX = ".pages";
    private static final Set<Path> ACTIVE = new HashSet<>();

    private final Path path;
    private final Path delta;
    final UUID id;
    private boolean closed;

    private WorldBlob(Path path, UUID id) {
        this.path = path;
        this.id = id;
        delta = path.resolveSibling(id + DELTA_SUFFIX);
    }

    static Path root(World world) throws IOException {
        if (world == null || world.isRemote || world.getSaveHandler() == null) {
            throw new IOException("No OC2 server world");
        }
        File base = world.getSaveHandler()
            .getWorldDirectory();
        if (base == null) throw new IOException("No server save directory");
        return base.toPath()
            .toRealPath();
    }

    private static Path directory(Path root, String name) throws IOException {
        for (String part : new String[] { "oc2", name }) {
            root = root.resolve(part);
            Files.createDirectories(root);
            if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Invalid OC2 storage directory");
            }
        }
        return root;
    }

    static UUID parse(String reference) throws IOException {
        if (reference.length() == 36) {
            try {
                UUID parsed = UUID.fromString(reference);
                if (parsed.toString()
                    .equals(reference)) return parsed;
            } catch (IllegalArgumentException ignored) {
                // Invalid or non-canonical NBT is not a request for new storage.
            }
        }
        throw new IOException("Invalid OC2 storage reference");
    }

    static synchronized WorldBlob open(Path world, boolean snapshot, String reference) throws IOException {
        Path directory = directory(world, snapshot ? "snapshots" : "media");
        UUID id = reference == null ? UUID.randomUUID() : parse(reference);
        Path path = directory.resolve(id + SUFFIX);
        if (ACTIVE.contains(path)) throw new MountContext.Failure("storage_inconsistent");

        if (reference == null) {
            if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(directory.resolve(id + DELTA_SUFFIX), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("OC2 storage ID collision");
            }
            checkQuota(directory);
        } else {
            if (!snapshot && Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                Path retired = directory(world, "trash").resolve(id + SUFFIX);
                if (Files.isRegularFile(retired, LinkOption.NOFOLLOW_LINKS)) {
                    checkQuota(directory);
                    Files.move(retired, path);
                }
            }
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new NoSuchFileException(path.toString());
            }
        }
        ACTIVE.add(path);
        return new WorldBlob(path, id);
    }

    // Existing media in unloaded chunks are indistinguishable from discarded items. Never evict them by age.
    private static void checkQuota(Path directory) throws IOException {
        int left = Config.maxBlobCount;
        if (left <= 0) return;
        for (Path active : ACTIVE) {
            if (directory.equals(active.getParent()) && Files.notExists(active, LinkOption.NOFOLLOW_LINKS)) {
                if (--left <= 0) throw new MountContext.Failure("storage_full");
            }
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, "*" + SUFFIX)) {
            for (Path ignored : entries) {
                if (--left <= 0) throw new MountContext.Failure("storage_full");
            }
        }
    }

    /** Only confirmed erasures use the trash. A copied stack or world rollback can still reclaim the file. */
    static synchronized void retire(Path world, NBTTagCompound reference) throws IOException {
        UUID id = parse(reference.getString(MediaState.BLOB));
        Path path = directory(world, "media").resolve(id + SUFFIX);
        if (ACTIVE.contains(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
        // A crash between a guest flush and a world save may have left unmerged writes.
        if (!Files.notExists(path.resolveSibling(id + DELTA_SUFFIX), LinkOption.NOFOLLOW_LINKS)) return;
        if (!Medium.mayRetire(new WorldBlob(path, id), reference)) return;
        int limit = Config.maxTrashedBlobCount;
        if (limit <= 0) {
            // The administrator disabled trash. Only a verified, explicit erasure reaches this branch.
            Files.delete(path);
            return;
        }
        Path trash = directory(world, "trash");
        long now = System.currentTimeMillis();
        long cutoff = now - TimeUnit.HOURS.toMillis(Math.max(0, Config.blobEvictionGraceHours));
        Path oldest = null;
        int count = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(trash, "*" + SUFFIX)) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                String name = file.getFileName()
                    .toString();
                try {
                    parse(name.substring(0, name.length() - SUFFIX.length()));
                } catch (IOException ignored) {
                    continue;
                }
                ++count;
                long modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)
                    .toMillis();
                if (modified < cutoff) {
                    cutoff = modified;
                    oldest = file;
                }
            }
        }
        if (count >= limit) {
            if (oldest == null) return;
            Files.delete(oldest);
        }
        Files.setLastModifiedTime(path, FileTime.fromMillis(now));
        Files.move(path, trash.resolve(path.getFileName()));
    }

    DataInputStream input(long maxSize) throws IOException {
        return input(path, maxSize);
    }

    DataInputStream pending(long maxSize) throws IOException {
        return Files.notExists(delta, LinkOption.NOFOLLOW_LINKS) ? null : input(delta, maxSize);
    }

    private DataInputStream input(Path path, long maxSize) throws IOException {
        ensureOpen();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > maxSize) {
            throw new IOException("Invalid OC2 storage file");
        }
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)));
    }

    long size() throws IOException {
        ensureOpen();
        return Files.size(path);
    }

    /** Publish only after a complete write. A failed save must leave the previous version readable. */
    void replace(Writer writer) throws IOException {
        replace(path, writer);
    }

    void replacePages(Writer writer) throws IOException {
        replace(delta, writer);
    }

    void discardPages() throws IOException {
        ensureOpen();
        Files.deleteIfExists(delta);
    }

    private void replace(Path path, Writer writer) throws IOException {
        ensureOpen();
        Path temp = Files.createTempFile(path.getParent(), ".save-", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(Channels.newOutputStream(channel)))) {
                writer.write(out);
                out.flush();
                channel.force(true);
            }
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void ensureOpen() throws IOException {
        if (closed) throw new IOException("OC2 storage is closed");
    }

    void delete() throws IOException {
        ensureOpen();
        Files.deleteIfExists(path);
    }

    @Override
    public void close() {
        synchronized (WorldBlob.class) {
            if (!closed) {
                closed = true;
                ACTIVE.remove(path);
            }
        }
    }

    @FunctionalInterface
    interface Writer {

        void write(DataOutputStream out) throws IOException;
    }
}
