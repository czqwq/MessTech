/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.UUID;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import li.cil.oc2.Config;
import li.cil.oc2.vm.MountContext;

public class StorageTest {

    @Rule
    public final TemporaryFolder save = new TemporaryFolder();

    private Path root() {
        return save.getRoot()
            .toPath();
    }

    private SnapshotStore snapshot(String id) throws IOException {
        return new SnapshotStore(WorldBlob.open(root(), true, id));
    }

    private Medium floppy(ItemStack stack) throws IOException {
        return Medium.open(root(), "floppy", "", stack, bytes -> assertEquals(Config.floppySize, bytes), () -> {});
    }

    private Path mediumPath(ItemStack stack) {
        return root().resolve(
            "oc2/media/" + stack.getTagCompound()
                .getString(MediaState.BLOB) + ".oc2");
    }

    private Path pagesPath(ItemStack stack) {
        return root().resolve(
            "oc2/media/" + stack.getTagCompound()
                .getString(MediaState.BLOB) + ".pages");
    }

    private Path copyFlush(ItemStack stack) throws IOException {
        Path copy = save.newFolder()
            .toPath();
        Path directory = Files.createDirectories(copy.resolve("oc2/media"));
        for (Path path : new Path[] { mediumPath(stack), pagesPath(stack) }) {
            Files.copy(path, directory.resolve(path.getFileName()));
        }
        return copy;
    }

    @Test
    public void snapshotStreamsAcrossUnloadAndRejectsBadReferences() throws IOException {
        String id;
        try (SnapshotStore active = snapshot(null)) {
            active.write(out -> { for (int i = 0; i < 100_000; ++i) out.writeInt(i); });
            NBTTagCompound reference = active.reference();
            id = reference.getString("id");
            assertEquals(
                1,
                reference.func_150296_c()
                    .size());
            assertThrows(IOException.class, () -> snapshot(reference.getString("id")));
            assertThrows(IOException.class, () -> WorldBlob.open(root(), false, reference.getString("id")));
            assertThrows(
                IOException.class,
                () -> WorldBlob.open(
                    save.newFolder()
                        .toPath(),
                    true,
                    reference.getString("id")));
        }

        try (SnapshotStore loaded = snapshot(id)) {
            loaded.read(in -> { for (int i = 0; i < 100_000; ++i) assertEquals(i, in.readInt()); });
            assertThrows(IOException.class, () -> loaded.read(in -> in.readInt()));
            loaded.delete();
        }
        assertThrows(IOException.class, () -> snapshot(id));
        assertThrows(IOException.class, () -> snapshot("../level.dat"));
        assertThrows(IOException.class, () -> snapshot("1-2-3-4-5"));
        assertThrows(
            IOException.class,
            () -> snapshot(
                UUID.randomUUID()
                    .toString()));
    }

    @Test
    public void failedSnapshotWriteKeepsPreviousVersionAndChecksTrailer() throws IOException {
        byte[] previous = new byte[128 * 1024];
        Arrays.fill(previous, (byte) 31);
        try (SnapshotStore active = snapshot(null)) {
            active.write(previous);
            assertThrows(IOException.class, () -> active.write(out -> {
                out.writeLong(1234L);
                throw new IOException("injected write failure");
            }));
            assertArrayEquals(previous, active.read());

            Path file = root().resolve(
                "oc2/snapshots/" + active.reference()
                    .getString("id") + ".oc2");
            byte[] data = Files.readAllBytes(file);
            data[data.length - 8] ^= 0x40; // gzip CRC32
            Files.write(file, data);
            assertThrows(IOException.class, active::read);
        }
    }

    @Test
    public void taggedRamCanStreamPastTheByteArrayLimitWithoutAllocatingTheWholeImage() throws IOException {
        byte[] chunk = new byte[64 << 10];
        int chunks = (128 << 20) / chunk.length + 1;
        try (SnapshotStore active = snapshot(null)) {
            active.write(out -> {
                for (int i = 0; i < chunks; i++) {
                    chunk[0] = (byte) i;
                    out.write(chunk);
                }
            });
            active.read(in -> {
                for (int i = 0; i < chunks; i++) {
                    in.readFully(chunk);
                    assertEquals((byte) i, chunk[0]);
                }
            });
        }
    }

    @Test
    public void quotaIncludesUnwrittenReservationsButReleasesThemOnClose() throws IOException {
        int limit = Config.maxBlobCount;
        try {
            Config.maxBlobCount = 1;
            try (SnapshotStore pending = snapshot(null)) {
                assertThrows(MountContext.Failure.class, () -> snapshot(null));
            }
            String id;
            try (SnapshotStore active = snapshot(null)) {
                active.write(new byte[] { 1, 2, 3 });
                id = active.reference()
                    .getString("id");
            }
            assertThrows(MountContext.Failure.class, () -> snapshot(null));
            try (SnapshotStore existing = snapshot(id)) {
                existing.delete();
            }
        } finally {
            Config.maxBlobCount = limit;
        }
    }

    @Test
    public void diskBoundsFlushAndVersionSurviveStackTransfer() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        String identity;
        try (Medium disk = floppy(stack)) {
            assertEquals(
                0xE5,
                disk.getInputStream()
                    .read());
            assertTrue(disk.takeAccess());
            assertFalse(disk.takeAccess());
            long last = disk.getCapacity() - 1;
            assertThrows(IllegalArgumentException.class, () -> disk.getInputStream(-1));
            assertThrows(IllegalArgumentException.class, () -> disk.getOutputStream(Long.MAX_VALUE));
            try (OutputStream out = disk.getOutputStream(last)) {
                assertThrows(IOException.class, () -> out.write(new byte[] { 4, 5 }));
                out.write(42);
                assertThrows(IOException.class, () -> out.write(43));
            }
            disk.flush();
            identity = disk.identity();
            assertTrue(
                stack.getTagCompound()
                    .toString()
                    .length() < 512);
        }
        ItemStack moved = stack.copy();
        try (Medium disk = floppy(moved)) {
            assertEquals(identity, disk.identity());
            assertEquals(
                42,
                disk.getInputStream(disk.getCapacity() - 1)
                    .read());
        }
    }

    @Test
    public void recoveryMergesEveryFlushedPageAndDiscardsAnAlreadyMergedOverlay() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        Path recovered;
        String identity;
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream(4095)
                .write(new byte[] { 1, 2 });
            disk.flush();
            disk.getOutputStream(3 * 4096)
                .write(3);
            disk.flush();
            assertTrue(Files.size(pagesPath(stack)) < Files.size(mediumPath(stack)));
            recovered = copyFlush(stack);
            identity = disk.identity();
        }
        assertFalse(Files.exists(pagesPath(stack)));
        Path overlay = recovered.resolve("oc2/media")
            .resolve(pagesPath(stack).getFileName());
        byte[] pending = Files.readAllBytes(overlay);
        ItemStack restored = stack.copy();
        try (Medium disk = Medium.open(recovered, "floppy", "", restored, bytes -> {}, () -> {})) {
            assertEquals(identity, disk.identity());
            assertEquals(
                1,
                disk.getInputStream(4095)
                    .read());
            assertEquals(
                2,
                disk.getInputStream(4096)
                    .read());
            assertEquals(
                3,
                disk.getInputStream(3 * 4096)
                    .read());
            disk.getOutputStream(4096)
                .write(4);
            disk.save();
            assertFalse(Files.exists(overlay));
        }
        // Simulate a crash after the base generation was committed but before the overlay was deleted.
        Files.write(overlay, pending);
        try (Medium disk = Medium.open(recovered, "floppy", "", restored, bytes -> {}, () -> {})) {
            assertEquals(
                4,
                disk.getInputStream(4096)
                    .read());
            assertFalse(Files.exists(overlay));
        }
    }

    @Test
    public void recoveringFlushedWritesWithoutNewWritesPreservesTheSavedStackRevision() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        Path recovered;
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream(1234)
                .write(76);
            disk.flush();
            recovered = copyFlush(stack);
        }
        // The server might crash after the overlay was merged but before the drive's chunk was saved.
        try (Medium recoveredDisk = Medium.open(recovered, "floppy", "", stack.copy(), bytes -> {}, () -> {})) {
            assertEquals(
                76,
                recoveredDisk.getInputStream(1234)
                    .read());
        }
        assertFalse(
            Files.exists(
                recovered.resolve("oc2/media")
                    .resolve(pagesPath(stack).getFileName())));
        try (Medium reloaded = Medium.open(recovered, "floppy", "", stack.copy(), bytes -> {}, () -> {})) {
            assertEquals(
                76,
                reloaded.getInputStream(1234)
                    .read());
        }
    }

    @Test
    public void failedSaveCanBeRetriedBeforeRemovalOrRecoveredAfterForcedUnload() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        try (Medium disk = floppy(stack)) {
            Path file = mediumPath(stack);
            Path backup = Files.move(file, root().resolve("backup"));
            // A nonempty directory cannot be replaced by the file being committed.
            Files.createFile(
                Files.createDirectory(file)
                    .resolve("occupied"));
            disk.getOutputStream(912)
                .write(33);
            assertThrows(IOException.class, disk::save);
            assertEquals(
                33,
                disk.getInputStream(912)
                    .read());
            Files.delete(file.resolve("occupied"));
            Files.delete(file);
            Files.move(backup, file);
            disk.save();
        }
        Medium disk = floppy(stack);
        assertEquals(
            33,
            disk.getInputStream(912)
                .read());
        Path file = mediumPath(stack);
        Path backup = Files.move(file, root().resolve("backup"));
        Files.createFile(
            Files.createDirectory(file)
                .resolve("occupied"));
        disk.getOutputStream(913)
            .write(34);
        disk.close();
        assertTrue(Files.isRegularFile(pagesPath(stack)));
        Files.delete(file.resolve("occupied"));
        Files.delete(file);
        Files.move(backup, file);
        try (Medium recovered = floppy(stack)) {
            assertEquals(
                33,
                recovered.getInputStream(912)
                    .read());
            assertEquals(
                34,
                recovered.getInputStream(913)
                    .read());
        }
    }

    @Test
    public void corruptPendingPagesAreNeitherSilentlyDroppedNorRetired() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        Path recovered;
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream(8192)
                .write(99);
            disk.flush();
            recovered = copyFlush(stack);
        }
        Path overlay = recovered.resolve("oc2/media")
            .resolve(pagesPath(stack).getFileName());
        byte[] invalid = Files.readAllBytes(overlay);
        invalid[invalid.length - 1] ^= 0x40;
        Files.write(overlay, invalid);
        assertThrows(IOException.class, () -> Medium.open(recovered, "floppy", "", stack, bytes -> {}, () -> {}));
        assertTrue(MediaState.corrupted(stack));
        WorldBlob.retire(recovered, stack.getTagCompound());
        assertTrue(
            Files.isRegularFile(
                recovered.resolve("oc2/media")
                    .resolve(mediumPath(stack).getFileName())));
        assertArrayEquals(invalid, Files.readAllBytes(overlay));
    }

    @Test
    public void duplicateWhileInUseAndStaleCopyAfterWriteAreRejected() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        ItemStack copy;
        try (Medium first = floppy(stack)) {
            copy = stack.copy();
            assertThrows(MountContext.Failure.class, () -> floppy(stack.copy()));
        }
        try (Medium next = floppy(stack)) {
            next.getOutputStream()
                .write(91);
        }
        WorldBlob.retire(root(), copy.getTagCompound());
        assertTrue(Files.isRegularFile(mediumPath(stack)));
        assertThrows(MountContext.Failure.class, () -> floppy(copy));
        assertTrue(MediaState.inconsistent(copy));
        assertFalse(MediaState.corrupted(copy));
        ItemStack acknowledged = MediaState.reset(copy);
        assertTrue(MediaState.inconsistent(copy));
        assertTrue(MediaState.acknowledged(acknowledged));
        assertEquals(
            stack.getTagCompound()
                .getString(MediaState.BLOB),
            acknowledged.getTagCompound()
                .getString(MediaState.BLOB));
        try (Medium current = floppy(acknowledged)) {
            assertEquals(
                91,
                current.getInputStream()
                    .read());
            assertFalse(MediaState.acknowledged(acknowledged));
        }
        try (Medium current = floppy(stack)) {
            assertEquals(
                91,
                current.getInputStream()
                    .read());
        }
    }

    @Test
    public void malformedSizeChecksumOrMissingFileNeverSilentlyCreatesABlankDisk() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream()
                .write(91);
        }
        Path path = mediumPath(stack);
        ItemStack forged = stack.copy();
        forged.getTagCompound()
            .setInteger(MediaState.CAPACITY, 1);
        assertThrows(IOException.class, () -> floppy(forged));
        assertTrue(MediaState.corrupted(forged));

        byte[] invalid = Files.readAllBytes(path);
        invalid[invalid.length - 1] ^= 0x40;
        Files.write(path, invalid);
        assertThrows(IOException.class, () -> floppy(stack));
        assertTrue(MediaState.corrupted(stack));
        assertArrayEquals(invalid, Files.readAllBytes(path));

        ItemStack repaired = MediaState.reset(stack);
        assertFalse(MediaState.needsRepair(repaired));
        assertEquals(
            Config.floppySize,
            repaired.getTagCompound()
                .getInteger(MediaState.CAPACITY));
        assertFalse(
            repaired.getTagCompound()
                .hasKey(MediaState.BLOB));
        assertTrue(MediaState.corrupted(stack));
        try (Medium blank = floppy(repaired)) {
            assertNotEquals(path, mediumPath(repaired));
            assertEquals(
                0xE5,
                blank.getInputStream()
                    .read());
        }
        Files.delete(path);
        assertThrows(IOException.class, () -> floppy(stack));
        assertFalse(Files.exists(path));
    }

    @Test
    public void missingUuidIsNotARequestForBlankStorage() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream()
                .write(54);
        }
        Path original = mediumPath(stack);
        stack.getTagCompound()
            .removeTag(MediaState.BLOB);
        assertThrows(MountContext.Failure.class, () -> floppy(stack));
        assertTrue(MediaState.corrupted(stack));
        assertFalse(
            stack.getTagCompound()
                .hasKey(MediaState.BLOB));
        assertTrue(Files.isRegularFile(original));
    }

    @Test
    public void absentImageOrMemoryDenialDoesNotClaimTheItem() {
        ItemStack missing = new ItemStack(new Item());
        assertThrows(
            IOException.class,
            () -> Medium.open(root(), "hard_drive_small", "no-template", missing, bytes -> fail(), () -> fail()));
        assertFalse(missing.hasTagCompound());
        assertThrows(
            IOException.class,
            () -> Medium.open(
                root(),
                "floppy",
                "",
                missing,
                bytes -> { throw new MountContext.Failure("insufficient_memory"); },
                () -> fail()));
        assertFalse(missing.hasTagCompound());
    }

    @Test
    public void erasureOnlyRetiresClosedFilesAndRollbackCanReclaimThem() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream()
                .write(23);
            WorldBlob.retire(root(), stack.getTagCompound());
            assertTrue(Files.isRegularFile(mediumPath(stack)));
        }
        WorldBlob.retire(root(), stack.getTagCompound());
        assertFalse(Files.exists(mediumPath(stack)));
        try (Medium restored = floppy(stack)) {
            assertEquals(
                23,
                restored.getInputStream()
                    .read());
        }
        assertTrue(Files.isRegularFile(mediumPath(stack)));
    }

    @Test
    public void aNewDiskCanRetryAfterAnUnwrittenBlobLeaseIsReleased() throws IOException {
        int previousLimit = Config.maxBlobCount;
        try {
            Config.maxBlobCount = 1;
            ItemStack stack = new ItemStack(new Item());
            try (WorldBlob occupied = WorldBlob.open(root(), false, null)) {
                MountContext.Retry failure = assertThrows(MountContext.Retry.class, () -> floppy(stack));
                assertEquals("gui.oc2.computer.error.storage_full", failure.getMessage());
                assertFalse(MediaState.needsRepair(stack));
                assertFalse(
                    stack.hasTagCompound() && stack.getTagCompound()
                        .hasKey(MediaState.BLOB));
            }
            try (Medium disk = floppy(stack)) {
                assertTrue(Files.isRegularFile(mediumPath(stack)));
            }
        } finally {
            Config.maxBlobCount = previousLimit;
        }
    }

    @Test
    public void aRetiredMediumIsValidatedBeforeReclaimingItsQuotaSlot() throws IOException {
        int previousLimit = Config.maxBlobCount;
        int previousTrash = Config.maxTrashedBlobCount;
        try {
            Config.maxBlobCount = 1;
            Config.maxTrashedBlobCount = 2;
            ItemStack stack = new ItemStack(new Item());
            try (Medium disk = floppy(stack)) {
                disk.getOutputStream()
                    .write(65);
            }
            WorldBlob.retire(root(), stack.getTagCompound());
            Path trash = root().resolve("oc2/trash")
                .resolve(mediumPath(stack).getFileName());
            ItemStack forged = stack.copy();
            forged.getTagCompound()
                .removeTag(MediaState.REVISION);
            assertThrows(MountContext.Failure.class, () -> floppy(forged));
            assertTrue(Files.isRegularFile(trash));
            assertFalse(Files.exists(mediumPath(stack)));
            ItemStack replacement = new ItemStack(new Item());
            try (Medium occupied = floppy(replacement)) {
                MountContext.Retry failure = assertThrows(MountContext.Retry.class, () -> floppy(stack));
                assertEquals("gui.oc2.computer.error.storage_full", failure.getMessage());
                assertFalse(MediaState.needsRepair(stack));
                assertTrue(Files.isRegularFile(trash));
            }
            WorldBlob.retire(root(), replacement.getTagCompound());
            try (Medium recovered = floppy(stack)) {
                assertEquals(
                    65,
                    recovered.getInputStream()
                        .read());
                assertFalse(Files.exists(trash));
            }
        } finally {
            Config.maxBlobCount = previousLimit;
            Config.maxTrashedBlobCount = previousTrash;
        }
    }

    @Test
    public void fullTrashRespectsGraceAndRecyclesOnlyExplicitlyRetiredMedia() throws IOException {
        int previousLimit = Config.maxBlobCount;
        int previousTrash = Config.maxTrashedBlobCount;
        int previousGrace = Config.blobEvictionGraceHours;
        try {
            Config.maxBlobCount = 2;
            Config.maxTrashedBlobCount = 1;
            Config.blobEvictionGraceHours = 24;
            ItemStack original = new ItemStack(new Item());
            ItemStack erased = new ItemStack(new Item());
            ItemStack queued = new ItemStack(new Item());
            try (Medium disk = floppy(original)) {
                disk.getOutputStream()
                    .write(41);
            }
            Files.setLastModifiedTime(mediumPath(original), FileTime.fromMillis(0));
            try (Medium disk = floppy(erased)) {
                disk.getOutputStream()
                    .write(42);
            }
            WorldBlob.retire(root(), erased.getTagCompound());
            try (Medium disk = floppy(queued)) {
                disk.getOutputStream()
                    .write(43);
            }
            WorldBlob.retire(root(), queued.getTagCompound());
            Path retired = root().resolve(
                "oc2/media/" + queued.getTagCompound()
                    .getString(MediaState.BLOB) + ".retired");
            ItemStack next = new ItemStack(new Item());
            assertTrue(Files.isRegularFile(retired));
            assertThrows(MountContext.Failure.class, () -> floppy(next));
            try (Medium recovered = floppy(queued)) {
                assertEquals(
                    43,
                    recovered.getInputStream()
                        .read());
            }
            WorldBlob.retire(root(), queued.getTagCompound());
            Files.setLastModifiedTime(retired, FileTime.fromMillis(0));
            try (Medium allocated = floppy(next); Medium existing = floppy(original)) {
                assertFalse(Files.exists(retired));
                assertEquals(
                    41,
                    existing.getInputStream()
                        .read());
            }
            assertTrue(
                Files.isRegularFile(
                    root().resolve("oc2/trash")
                        .resolve(mediumPath(erased).getFileName())));
        } finally {
            Config.maxBlobCount = previousLimit;
            Config.maxTrashedBlobCount = previousTrash;
            Config.blobEvictionGraceHours = previousGrace;
        }
    }

    @Test
    public void changingCapacityLimitsCannotTruncateOrInvalidateExistingMedia() throws IOException {
        int previousLimit = Config.maxBlobCapacity;
        try {
            ItemStack stack = new ItemStack(new Item());
            try (Medium disk = floppy(stack)) {
                disk.getOutputStream(Config.floppySize - 1)
                    .write(231);
            }
            NBTTagCompound saved = (NBTTagCompound) stack.getTagCompound()
                .copy();
            Config.maxBlobCapacity = 8192;
            MountContext.Failure failure = assertThrows(MountContext.Failure.class, () -> floppy(stack));
            assertEquals("gui.oc2.computer.error.storage_full", failure.getMessage());
            assertFalse(failure instanceof MountContext.Retry);
            assertEquals(saved, stack.getTagCompound());
            Config.maxBlobCapacity = 0;
            try (Medium disk = floppy(stack)) {
                assertEquals(
                    231,
                    disk.getInputStream(Config.floppySize - 1)
                        .read());
            }
            ItemStack huge = new ItemStack(new Item());
            huge.setTagCompound(new NBTTagCompound());
            huge.getTagCompound()
                .setInteger(MediaState.CAPACITY, Integer.MAX_VALUE);
            assertThrows(
                MountContext.Failure.class,
                () -> Medium
                    .open(root(), "hard_drive_small", "", huge, bytes -> fail("No allocation allowed"), () -> fail()));
            assertFalse(
                huge.getTagCompound()
                    .hasKey(MediaState.BLOB));
        } finally {
            Config.maxBlobCapacity = previousLimit;
        }
    }

    @Test
    public void disabledTrashFreesQuotaOnlyForVerifiedErasure() throws IOException {
        int previousLimit = Config.maxBlobCount;
        int previousTrash = Config.maxTrashedBlobCount;
        try {
            Config.maxBlobCount = 1;
            Config.maxTrashedBlobCount = 0;
            ItemStack stack = new ItemStack(new Item());
            try (Medium disk = floppy(stack)) {
                WorldBlob.retire(root(), stack.getTagCompound());
                assertTrue(Files.exists(mediumPath(stack)));
                disk.getOutputStream()
                    .write(123);
            }
            NBTTagCompound stale = (NBTTagCompound) stack.getTagCompound()
                .copy();
            stale.removeTag(MediaState.REVISION);
            WorldBlob.retire(root(), stale);
            assertTrue(Files.exists(mediumPath(stack)));
            ItemStack next = new ItemStack(new Item());
            assertThrows(MountContext.Failure.class, () -> floppy(next));
            WorldBlob.retire(root(), stack.getTagCompound());
            assertFalse(Files.exists(mediumPath(stack)));
            try (Medium disk = floppy(next)) {
                assertEquals(
                    0xE5,
                    disk.getInputStream()
                        .read());
            }
        } finally {
            Config.maxBlobCount = previousLimit;
            Config.maxTrashedBlobCount = previousTrash;
        }
    }

    @Test
    public void failedAllocationOnAnExistingDiskDoesNotClaimOrCorruptIt() throws IOException {
        ItemStack stack = new ItemStack(new Item());
        try (Medium disk = floppy(stack)) {
            disk.getOutputStream()
                .write(76);
        }
        NBTTagCompound tag = (NBTTagCompound) stack.getTagCompound()
            .copy();
        MountContext.Failure failure = assertThrows(
            MountContext.Failure.class,
            () -> Medium.open(
                root(),
                "floppy",
                "",
                stack,
                bytes -> { throw new OutOfMemoryError("simulated allocation failure"); },
                () -> fail("An allocation failure must not change the stack")));
        assertEquals("gui.oc2.computer.error.insufficient_memory", failure.getMessage());
        assertEquals(tag, stack.getTagCompound());
        assertThrows(
            IOException.class,
            () -> Medium.open(
                root(),
                "floppy",
                "",
                stack,
                bytes -> { throw new IOException("transient failure"); },
                () -> fail("Not proof of damage")));
        assertEquals(tag, stack.getTagCompound());
        // Even a template removed by a later reload is irrelevant once the disk has its own file.
        try (Medium disk = Medium.open(root(), "floppy", "removed-template", stack, bytes -> {}, () -> {})) {
            assertEquals(
                76,
                disk.getInputStream()
                    .read());
        }
    }

    @Test
    public void mediaAndLeaseIdentityAreLocalToTheirSaveDirectory() throws IOException {
        Path other = save.newFolder()
            .toPath();
        ItemStack original = new ItemStack(new Item());
        try (Medium disk = floppy(original)) {
            disk.getOutputStream()
                .write(27);
        }
        ItemStack moved = original.copy();
        assertThrows(MountContext.Failure.class, () -> Medium.open(other, "floppy", "", moved, bytes -> {}, () -> {}));
        assertTrue(MediaState.corrupted(moved));
        Path local = mediumPath(original);
        Files.copy(
            local,
            other.resolve("oc2/media")
                .resolve(local.getFileName()));
        try (Medium first = floppy(original);
            Medium second = Medium.open(other, "floppy", "", moved, bytes -> {}, () -> {})) {
            second.getOutputStream()
                .write(12);
            assertEquals(
                27,
                first.getInputStream()
                    .read());
            assertEquals(
                12,
                second.getInputStream()
                    .read());
        }
        assertFalse(MediaState.needsRepair(moved));
        try (Medium disk = floppy(original)) {
            assertEquals(
                27,
                disk.getInputStream()
                    .read());
        }
    }
}
