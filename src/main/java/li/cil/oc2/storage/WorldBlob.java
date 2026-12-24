/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.StreamCorruptedException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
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
    private static final String RETIRED_SUFFIX = ".retired";
    private static final Set<Path> ACTIVE = new HashSet<>();

    private final Path path;
    private final Path delta;
    private Path source;
    final UUID id;
    private boolean closed;

    private WorldBlob(Path path, UUID id) {
        this.path = path;
        this.source = path;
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
        throw new StreamCorruptedException("Invalid OC2 storage reference");
    }

    static synchronized WorldBlob open(Path world, boolean snapshot, String reference) throws IOException {
        Path directory = directory(world, snapshot ? "snapshots" : "media");
        UUID id = reference == null ? UUID.randomUUID() : parse(reference);
        Path path = directory.resolve(id + SUFFIX);
        if (ACTIVE.contains(path)) throw new MountContext.Failure("storage_inconsistent");

        WorldBlob lease = new WorldBlob(path, id);
        Path pending = directory.resolve(id + RETIRED_SUFFIX);
        if (reference == null) {
            if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(pending, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(directory.resolve(id + DELTA_SUFFIX), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("OC2 storage ID collision");
            }
            checkQuota(path, snapshot);
        } else {
            if (!snapshot && Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
                // Do not move a disk out of recovery storage merely because an item mentions its UUID.
                // Medium.open validates both the data and the item's revision before calling claim().
                lease.source = Files.isRegularFile(pending, LinkOption.NOFOLLOW_LINKS) ? pending
                    : directory(world, "trash").resolve(id + SUFFIX);
                if (!Files.notExists(lease.delta, LinkOption.NOFOLLOW_LINKS)) {
                    throw new StreamCorruptedException("Unexpected pending writes for retired OC2 medium");
                }
            }
            if (!Files.readAttributes(lease.source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                .isRegularFile()) {
                throw new StreamCorruptedException("Invalid OC2 storage file");
            }
        }
        ACTIVE.add(path);
        return lease;
    }

    void claim() throws IOException {
        synchronized (WorldBlob.class) {
            ensureOpen();
            if (source.equals(path)) return;
            // A queued erasure in the media directory still occupies its quota slot.
            if (!source.getParent()
                .equals(path.getParent())) checkQuota(path, false);
            Files.move(source, path);
            source = path;
        }
    }

    // Existing media in unloaded chunks are indistinguishable from discarded items. Never evict them by age.
    private static void checkQuota(Path allocating, boolean snapshot) throws IOException {
        int left = Config.maxBlobCount;
        if (left <= 0) return;
        Path directory = allocating.getParent();
        for (Path active : ACTIVE) {
            if (!allocating.equals(active) && directory.equals(active.getParent())
                && Files.notExists(active, LinkOption.NOFOLLOW_LINKS)) {
                --left;
            }
        }
        long cutoff = cutoff(System.currentTimeMillis());
        List<TrashEntry> expired = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path file : entries) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                if (idOf(file, SUFFIX) != null) {
                    --left;
                } else if (!snapshot) {
                    UUID id = idOf(file, RETIRED_SUFFIX);
                    if (id == null || ACTIVE.contains(directory.resolve(id + SUFFIX))) continue;
                    --left;
                    // If the recovery folder was full during a confirmed erase, the retired file is
                    // recoverable through the grace period. Only those files may expire under pressure.
                    long modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)
                        .toMillis();
                    if (modified <= cutoff) expired.add(new TrashEntry(file, modified));
                }
            }
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        if (left > 0) return;
        // Another lease may close or a retired file may expire. An oversized single disk is handled by Medium.
        if (left + expired.size() <= 0) throw new MountContext.Retry("storage_full");
        expired.sort(Comparator.comparingLong(TrashEntry::modified));
        for (TrashEntry file : expired) {
            Files.delete(file.path());
            if (++left > 0) return;
        }
    }

    private static long cutoff(long now) {
        return now - TimeUnit.HOURS.toMillis(Math.max(0, Config.blobEvictionGraceHours));
    }

    private static UUID idOf(Path file, String suffix) {
        String name = file.getFileName()
            .toString();
        if (name.length() != 36 + suffix.length() || !name.endsWith(suffix)) return null;
        try {
            return parse(name.substring(0, 36));
        } catch (IOException ignored) {
            return null;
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
        long cutoff = cutoff(now);
        List<TrashEntry> expired = new ArrayList<>();
        int count = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(trash, "*" + SUFFIX)) {
            for (Path file : files) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || idOf(file, SUFFIX) == null) continue;
                ++count;
                if (ACTIVE.contains(path.resolveSibling(file.getFileName()))) continue;
                long modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS)
                    .toMillis();
                if (modified <= cutoff) expired.add(new TrashEntry(file, modified));
            }
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        Files.setLastModifiedTime(path, FileTime.fromMillis(now));
        int needed = count - limit + 1;
        if (needed > expired.size()) {
            // Keep the grace period and both quotas. A future allocation may recycle this entry after expiry.
            Files.move(path, path.resolveSibling(id + RETIRED_SUFFIX));
            return;
        }
        if (needed > 0) {
            expired.sort(Comparator.comparingLong(TrashEntry::modified));
            for (int i = 0; i < needed; ++i) Files.delete(
                expired.get(i)
                    .path());
        }
        Files.move(path, trash.resolve(path.getFileName()));
    }

    private record TrashEntry(Path path, long modified) {}

    DataInputStream input(long maxSize) throws IOException {
        return input(source, maxSize);
    }

    DataInputStream pending(long maxSize) throws IOException {
        return Files.notExists(delta, LinkOption.NOFOLLOW_LINKS) ? null : input(delta, maxSize);
    }

    private DataInputStream input(Path path, long maxSize) throws IOException {
        ensureOpen();
        BasicFileAttributes attributes = Files
            .readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.size() > maxSize) {
            throw new StreamCorruptedException("Invalid OC2 storage file");
        }
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)));
    }

    long size() throws IOException {
        ensureOpen();
        return Files.size(source);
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
