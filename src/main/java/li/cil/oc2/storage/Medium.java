/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StreamCorruptedException;
import java.io.UncheckedIOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.BitSet;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc2.Config;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.api.device.BlockDevice;

/**
 * Fixed-capacity disk. The worker sees only this array and its private file lease, never an ItemStack or World.
 * The VM joins its worker before swapping a medium or committing a world save.
 */
final class Medium implements BlockDevice {

    private static final int MAGIC = 0x4F434401; // OCD, format 1
    private static final int PAGE_MAGIC = 0x4F435001; // OCP, format 1
    private static final int HEADER_SIZE = 56;
    private static final int PAGE_SIZE = 4096;
    private static final int FLASH_SIZE = 8192;

    private final WorldBlob file;
    private final int kind;
    private final byte[] bytes;
    private final BitSet changedPages = new BitSet();
    private long generation;
    private long revision;
    private long flushedRevision;
    private int checksum;
    private boolean dirty;
    private boolean cleanupPending;
    private boolean accessed;
    private boolean closed;

    private Medium(WorldBlob file, int kind, byte[] bytes) {
        this.file = file;
        this.kind = kind;
        this.bytes = bytes;
    }

    /**
     * Reserve memory before reading or allocating a disk. A removable drive retains its high-water reservation
     * for this boot, so repeatedly exchanging floppies cannot leak allocations or exceed the server budget.
     */
    @FunctionalInterface
    interface Reservation {

        void ensure(int bytes) throws IOException;
    }

    static Medium open(Path world, String item, String image, ItemStack stack, Reservation reservation,
        Runnable changed) throws IOException {
        int kind = switch (item) {
            case "flash_memory" -> 1;
            case "floppy" -> 2;
            case "hard_drive_small" -> 3;
            case "hard_drive_medium" -> 4;
            case "hard_drive_large" -> 5;
            default -> throw new MountContext.Failure("storage_corrupted");
        };
        if (stack.stackSize != 1) throw new MountContext.Failure("storage_inconsistent");

        NBTTagCompound tag = stack.getTagCompound();
        boolean existing = tag != null && tag.hasKey(MediaState.BLOB);
        if (tag != null && (existing ? !tag.hasKey(MediaState.BLOB, 8) || !tag.hasKey(MediaState.CAPACITY, 3)
            : tag.hasKey(MediaState.REVISION) || tag.hasKey(MediaState.PREVIOUS))) {
            // An incomplete reference is not an uninitialized disk. Never silently replace its data.
            MediaState.flag(stack, false);
            changed.run();
            throw new MountContext.Failure("storage_corrupted");
        }
        WorldBlob lease = null;
        Medium disk;
        boolean mounted = false;
        try {
            if (existing) {
                try {
                    lease = WorldBlob.open(world, false, tag.getString(MediaState.BLOB));
                    disk = restore(lease, kind, tag, reservation);
                } catch (MountContext.Failure e) {
                    if ("gui.oc2.computer.error.storage_inconsistent".equals(e.getMessage())) {
                        MediaState.flag(stack, true);
                        changed.run();
                    }
                    throw e;
                } catch (NoSuchFileException | StreamCorruptedException | EOFException e) {
                    // A temporarily inaccessible file or other I/O failure is not proof of corruption.
                    MediaState.flag(stack, false);
                    changed.run();
                    MountContext.Failure error = new MountContext.Failure("storage_corrupted");
                    error.initCause(e);
                    throw error;
                }
                if (!MediaState.acknowledged(stack) && !matches(disk.revision, tag)) {
                    MediaState.flag(stack, true);
                    changed.run();
                    throw new MountContext.Failure("storage_inconsistent");
                }
                // Recover a retired disk only after verifying its header, contents and stack revision.
                lease.claim();
            } else {
                lease = WorldBlob.open(world, false, null);
                int capacity = tag != null && tag.hasKey(MediaState.CAPACITY, 3) ? tag.getInteger(MediaState.CAPACITY)
                    : 0;
                disk = initialize(lease, image, kind, capacity, reservation);
                disk.revision = token();
                disk.dirty = true;
                disk.save();
            }

            // The new token is in the actual stack *before* it can be copied by a hopper or ejection.
            // Until the first write, the file still has its previous token. No disk rewrite on a read-only boot.
            long previous = disk.revision;
            disk.flushedRevision = previous;
            disk.revision = token();
            MediaState.mounted(stack, lease.id.toString(), previous, disk.revision, disk.bytes.length);
            changed.run();
            mounted = true;
            return disk;
        } finally {
            if (!mounted && lease != null) lease.close();
        }
    }

    private static long token() {
        return UUID.randomUUID()
            .getLeastSignificantBits();
    }

    private static boolean matches(long revision, NBTTagCompound tag) {
        return tag.hasKey(MediaState.REVISION, 4) && (revision == tag.getLong(MediaState.REVISION)
            || tag.hasKey(MediaState.PREVIOUS, 4) && revision == tag.getLong(MediaState.PREVIOUS));
    }

    /** A stale copy that was never mounted must not retire someone else's more recent data. */
    static boolean mayRetire(WorldBlob file, NBTTagCompound tag) throws IOException {
        if (!tag.hasKey(MediaState.CAPACITY, 3) || tag.getInteger(MediaState.CAPACITY) <= 0) return false;
        try (DataInputStream in = file.input(Integer.MAX_VALUE)) {
            if (in.readInt() != MAGIC || in.readLong() != file.id.getMostSignificantBits()
                || in.readLong() != file.id.getLeastSignificantBits()) return false;
            in.readInt(); // medium kind
            return in.readInt() == tag.getInteger(MediaState.CAPACITY) && matches(in.readLong(), tag);
        }
    }

    private static Medium initialize(WorldBlob file, String image, int kind, int capacity, Reservation reservation)
        throws IOException {
        String type = kind == 1 ? "flash" : kind == 2 ? "floppy" : "hdd";
        int size = switch (kind) {
            case 1 -> FLASH_SIZE;
            case 2 -> Config.floppySize;
            case 3 -> Config.hardDriveSmallSize;
            case 4 -> Config.hardDriveMediumSize;
            default -> Config.hardDriveLargeSize;
        };
        if (kind != 1 && capacity >= 4096) size = capacity;

        // Resolve images only for a new disk. Missing optional OS data must never create a permanent empty disk.
        if (!image.isEmpty()) {
            MediaImages.Descriptor source = MediaImages.describeLocal(image);
            if (source == null || !source.medium.equals(type)) {
                throw new MountContext.Failure(kind == 1 ? "missing_firmware" : "storage_corrupted");
            }
            size = Math.max(size, source.size);
        }
        checkSize(kind, size);
        byte[] bytes = allocate(size, image, reservation);
        if (image.isEmpty() && kind == 2) Arrays.fill(bytes, (byte) 0xE5); // CP/M unused directory entries
        return new Medium(file, kind, bytes);
    }

    private static byte[] allocate(int size, String image, Reservation reservation) throws IOException {
        try {
            reservation.ensure(size);
            if (image.isEmpty()) return new byte[size];
            byte[] bytes = MediaImages.read(image);
            if (bytes.length == 0 || bytes.length > size) throw new IOException("Invalid OC2 image length");
            return bytes.length < size ? Arrays.copyOf(bytes, size) : bytes;
        } catch (OutOfMemoryError error) {
            // The configured VM budget can exceed remaining Java heap space. The same disk should be
            // retryable when memory becomes available, without flagging it for repair.
            MountContext.Failure failure = new MountContext.Failure("insufficient_memory");
            failure.initCause(error);
            throw failure;
        }
    }

    private static void checkSize(int kind, int size) throws IOException {
        if (size <= 0 || kind == 1 && size != FLASH_SIZE) throw new StreamCorruptedException("Invalid OC2 media size");
        if (size > MediaImages.capacityLimit(Config.maxBlobCapacity)) throw new MountContext.Failure("storage_full");
    }

    private static Medium restore(WorldBlob file, int kind, NBTTagCompound tag, Reservation reservation)
        throws IOException {
        int size = tag.getInteger(MediaState.CAPACITY);
        checkSize(kind, size);
        long length = HEADER_SIZE + (long) size;
        if (file.size() != length) throw new StreamCorruptedException("OC2 media length mismatch");
        try (DataInputStream in = file.input(length)) {
            if (in.readInt() != MAGIC || in.readLong() != file.id.getMostSignificantBits()
                || in.readLong() != file.id.getLeastSignificantBits()
                || in.readInt() != kind
                || in.readInt() != size) {
                throw new StreamCorruptedException("OC2 media header mismatch");
            }
            long token = in.readLong();
            long generation = in.readLong();
            long mergedGeneration = in.readLong();
            int checksum = in.readInt();
            Medium result = new Medium(file, kind, allocate(size, "", reservation));
            in.readFully(result.bytes);
            if (result.calculateChecksum() != checksum) throw new StreamCorruptedException("Corrupt OC2 medium");
            result.revision = token;
            result.generation = generation;
            result.checksum = checksum;
            result.restorePages(mergedGeneration);
            return result;
        }
    }

    private int calculateChecksum() {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return (int) crc.getValue();
    }

    /** Stable across clean mounts. Prevent resuming an old CPU snapshot against a newer disk. */
    String identity() {
        return file.id + "/" + (changedPages.isEmpty() ? checksum : calculateChecksum());
    }

    byte[] firmware() {
        return bytes;
    }

    boolean takeAccess() {
        boolean result = accessed;
        accessed = false;
        return result;
    }

    void save() throws IOException {
        // Never advance the base twice past the same overlay. If removing a committed overlay failed,
        // retry that step before rewriting the generation which records where the overlay came from.
        if (cleanupPending) discardCommittedPages();
        if (!dirty && changedPages.isEmpty()) return;
        int crc = calculateChecksum();
        long nextGeneration = token();
        file.replace(out -> {
            out.writeInt(MAGIC);
            out.writeLong(file.id.getMostSignificantBits());
            out.writeLong(file.id.getLeastSignificantBits());
            out.writeInt(kind);
            out.writeInt(bytes.length);
            // Merging a recovered overlay on a read-only boot must not invalidate the last saved item NBT.
            out.writeLong(dirty ? revision : flushedRevision);
            out.writeLong(nextGeneration);
            out.writeLong(generation);
            out.writeInt(crc);
            out.write(bytes);
        });
        generation = nextGeneration;
        checksum = crc;
        dirty = false;
        changedPages.clear();
        cleanupPending = true;
        discardCommittedPages();
    }

    private void discardCommittedPages() throws IOException {
        file.discardPages();
        cleanupPending = false;
    }

    /**
     * A guest flush may touch only one sector. Publish the changed pages as a single bounded overlay instead of
     * rewriting the whole disk each time. It covers every write since the last full save, not just this flush.
     * A world save or eject merges the overlay into a new base generation before unlinking it.
     */
    private void savePages() throws IOException {
        if (!dirty) return;
        int count = changedPages.cardinality();
        if ((long) count * PAGE_SIZE * 2 >= bytes.length) {
            save();
            return;
        }
        file.replacePages(raw -> {
            CRC32 crc = new CRC32();
            DataOutputStream out = new DataOutputStream(new CheckedOutputStream(raw, crc));
            out.writeInt(PAGE_MAGIC);
            out.writeLong(generation);
            out.writeLong(revision);
            out.writeInt(count);
            for (int page = changedPages.nextSetBit(0); page >= 0; page = changedPages.nextSetBit(page + 1)) {
                int start = page * PAGE_SIZE;
                out.writeInt(page);
                out.write(bytes, start, Math.min(PAGE_SIZE, bytes.length - start));
            }
            raw.writeInt((int) crc.getValue());
        });
        cleanupPending = false;
        flushedRevision = revision;
        dirty = false;
    }

    private void restorePages(long mergedGeneration) throws IOException {
        try (DataInputStream raw = file.pending(bytes.length)) {
            if (raw == null) return;
            CRC32 crc = new CRC32();
            DataInputStream in = new DataInputStream(new CheckedInputStream(raw, crc));
            if (in.readInt() != PAGE_MAGIC) throw new StreamCorruptedException("Invalid OC2 page header");
            long source = in.readLong();
            if (source == generation) {
                revision = in.readLong();
                int count = in.readInt();
                if (count < 1 || (long) count * PAGE_SIZE * 2 >= bytes.length) {
                    throw new StreamCorruptedException("Invalid OC2 page count");
                }
                for (int i = 0; i < count; ++i) {
                    int page = in.readInt();
                    if (page < 0 || page > (bytes.length - 1) / PAGE_SIZE || changedPages.get(page)) {
                        throw new StreamCorruptedException("Invalid OC2 page index");
                    }
                    changedPages.set(page);
                    int start = page * PAGE_SIZE;
                    in.readFully(bytes, start, Math.min(PAGE_SIZE, bytes.length - start));
                }
                if (raw.readInt() != (int) crc.getValue() || raw.read() != -1) {
                    throw new StreamCorruptedException("Corrupt OC2 pages");
                }
                return;
            }
            if (mergedGeneration == 0 || source != mergedGeneration) {
                throw new StreamCorruptedException("OC2 pages belong to a different disk generation");
            }
        }
        // A crash after the new base was committed but before removal of the old overlay.
        file.discardPages();
    }

    @Override
    public boolean isReadonly() {
        return false;
    }

    @Override
    public long getCapacity() {
        return closed ? 0 : bytes.length;
    }

    private int position(long offset) {
        if (closed || offset < 0 || offset >= bytes.length) throw new IllegalArgumentException("Invalid disk offset");
        return (int) offset;
    }

    @Override
    public InputStream getInputStream(long offset) {
        int index = position(offset);
        accessed = true;
        return new ByteArrayInputStream(bytes, index, bytes.length - index);
    }

    @Override
    public OutputStream getOutputStream(long offset) {
        return new OutputStream() {

            private int cursor = position(offset);

            @Override
            public void write(int value) throws IOException {
                if (closed || cursor == bytes.length) throw new IOException("End of OC2 medium");
                changedPages.set(cursor / PAGE_SIZE);
                bytes[cursor++] = (byte) value;
                accessed = true;
                dirty = true;
            }

            @Override
            public void write(byte[] source, int start, int count) throws IOException {
                if (closed || count < 0 || count > bytes.length - cursor) throw new IOException("End of OC2 medium");
                System.arraycopy(source, start, bytes, cursor, count);
                if (count == 0) return;
                changedPages.set(cursor / PAGE_SIZE, (cursor + count - 1) / PAGE_SIZE + 1);
                cursor += count;
                accessed = true;
                dirty = true;
            }
        };
    }

    @Override
    public void flush() {
        try {
            savePages();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        try {
            save();
        } catch (IOException failure) {
            // Forced unload cannot leave a mounted device alive. If the base is temporarily locked, the
            // same bounded, checksummed page overlay used by a guest flush can still preserve small writes.
            if (!dirty || changedPages.isEmpty() || (long) changedPages.cardinality() * PAGE_SIZE * 2 >= bytes.length) {
                throw failure;
            }
            try {
                savePages();
            } catch (IOException overlayFailure) {
                failure.addSuppressed(overlayFailure);
                throw failure;
            }
        } finally {
            closed = true;
            file.close();
        }
    }
}
