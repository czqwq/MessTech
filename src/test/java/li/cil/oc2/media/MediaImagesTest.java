package li.cil.oc2.media;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.common.hash.Hashing;

import li.cil.oc2.recipe.Recipes;

public class MediaImagesTest {

    @Rule
    public final TemporaryFolder config = new TemporaryFolder();

    private void initialize() {
        MediaImages.initialize(config.getRoot(), 16 << 20, 512 << 10);
    }

    @After
    public void reset() throws IOException {
        MediaImages.setRemote(null);
        MediaImages.initialize(config.newFolder(), 16 << 20, 512 << 10);
    }

    @Test
    public void bundledFirmwareAndBootDriveMatchPublishedImages() throws IOException {
        initialize();
        checkImage("flash/riscv", 4568, "9dd9f160b68102e14554a3f3548aec1c7b853a4621ef8dc0e59545e69aafb930");
        checkImage("flash/z80", 1024, "47303f1315087d1a97f4a99451941b36019e9f41c21a70521ff5c9737a3766da");
        checkImage("hdd/openos2", 2097152, "fcf30617a0463cb2608d85abbfbb7c395b8cf93bc6e7650cd7b4f9f1afdf39b9");
        checkImage("hdd/sedna", 8388608, "5e6763531fad446f0514ca9462182c214630d1603d747c84d7595ac30da4bf3c");
        assertTrue(MediaImages.describe("sedna").builtin);
        assertThrows(IOException.class, () -> MediaImages.read("oc2:block_devices/../../config.bin"));
        assertFalse(MediaImages.available(null));
        assertTrue(
            MediaImages.customImages()
                .isEmpty());
    }

    @Test
    public void cpmSystemIncludesAssemblerAndExamplesWithCrLfAndEof() throws IOException {
        initialize();
        byte[] image = MediaImages.read("floppy/cpm");
        assertEquals(524288, image.length);
        assertTrue(entry(image, "ZMAC    COM") >= 0);
        assertTrue(entry(image, "ZML     COM") >= 0);
        for (String file : new String[] { "OCAPI   INC", "REDSTN  Z80", "REDWAIT Z80", "SERCHAT Z80" }) {
            byte[] data = contents(image, file);
            assertTrue(new String(data, StandardCharsets.US_ASCII).contains("\r\n"));
            assertEquals(0x1A, data[data.length - 1]);
        }
        image[0] ^= 0x7F;
        assertNotEquals(image[0], MediaImages.read("oc2:block_devices/floppy/cpm.bin")[0]);
    }

    @Test
    public void cpmFilesAreSortedAndInvalidOnesDoNotDamageExistingFiles() throws IOException {
        write("data/z/cpm/one.txt", "loser");
        write("data/a/cpm/folder/ONE.TXT", "winner\n");
        write("data/a/cpm/extra.bin", new byte[] { 0, 10, 13, -1 });
        write("data/a/cpm/verylongfile.txt", "invalid");
        write("data/a/cpm/huge.txt", new byte[16385]);
        write("data/a/cpm/devlib.inc", "duplicate");
        initialize();
        byte[] disk = MediaImages.read("floppy/cpm");
        assertArrayEquals(
            "winner\r\n\032".getBytes(StandardCharsets.US_ASCII),
            Arrays.copyOf(contents(disk, "ONE     TXT"), 9));
        assertArrayEquals(new byte[] { 0, 10, 13, -1 }, Arrays.copyOf(contents(disk, "EXTRA   BIN"), 4));
        assertEquals(-1, entry(disk, "HUGE    TXT"));
        assertTrue(contents(disk, "DEVLIB  INC").length > 128);
    }

    @Test
    public void customMediaAndFullReplacementsRemainIsolated() throws IOException {
        write("data/oc2/block_devices/floppy/cpm.json", "{}");
        write("data/oc2/block_devices/floppy/cpm.bin", new byte[] { 42 });
        write("data/oc2/cpm/test.inc", "do not insert into an image replacement");
        write("data/demo/block_devices/hdd/linux.json", "{\"name\":\"Demo\",\"color\":\"cyan\"}");
        Path file = write("data/demo/block_devices/hdd/linux.bin", new byte[] { 1, 2, 3 });
        initialize();
        assertEquals(
            2,
            MediaImages.customImages()
                .size());
        assertArrayEquals(new byte[] { 42 }, MediaImages.read("floppy/cpm"));
        assertTrue(MediaImages.describe("oc2:floppy/cpm").builtin);
        String id = "demo:block_devices/hdd/linux.bin";
        MediaImages.Descriptor drive = MediaImages.describe(id);
        assertEquals("hdd", drive.medium);
        assertEquals(3, drive.size);
        assertEquals("cyan", drive.color);
        assertEquals("Demo", drive.name);
        assertFalse(drive.builtin);
        byte[] copy = MediaImages.read(id);
        copy[0] = 9;
        assertArrayEquals(new byte[] { 1, 2, 3 }, MediaImages.read(id));
        Files.write(file, new byte[4]);
        assertThrows(IOException.class, () -> MediaImages.read(id));
    }

    @Test
    public void invalidLegacyLinuxFallsBackToBundledDiskAndPacksStillOverrideIt() throws IOException {
        write("media/hdd/sedna.bin", new byte[] { 1 });
        initialize();
        MediaImages.publish(MediaImages.scan());
        assertEquals(8 << 20, MediaImages.read("sedna").length);
        Path json = write("data/oc2/block_devices/hdd/sedna.json", "{}");
        Path disk = write("data/oc2/block_devices/hdd/sedna.bin", new byte[] { 42 });
        MediaImages.publish(MediaImages.scan());
        assertArrayEquals(new byte[] { 42 }, MediaImages.read("hdd/sedna"));
        Files.delete(json);
        Files.delete(disk);
        MediaImages.publish(MediaImages.scan());
        assertEquals(8 << 20, MediaImages.describe("sedna").size);
    }

    @Test
    public void rejectsInvalidCustomMedia() throws IOException {
        write("data/test/block_devices/flash/large.json", "{}");
        write("data/test/block_devices/flash/large.bin", new byte[8193]);
        write("data/test/block_devices/hdd/no_image.json", "{}");
        write("data/test/block_devices/hdd/no_descriptor.bin", new byte[] { 12 });
        write("data/test/block_devices/hdd/bad.json", "[");
        write("data/test/block_devices/hdd/bad.bin", new byte[] { 12 });
        initialize();
        assertTrue(MediaImages.available("oc2:block_devices/hdd/sedna.bin"));
        assertTrue(
            MediaImages.customImages()
                .isEmpty());
        assertTrue(MediaImages.available("hdd/openos2"));
    }

    @Test
    public void lowServerCapacitySuppressesUnusableImagesButKeepsFirmware() {
        MediaImages.initialize(config.getRoot(), (8 << 20) - 1, 512 << 10);
        assertFalse(MediaImages.available("hdd/sedna"));
        assertTrue(MediaImages.available("hdd/openos2"));
        MediaImages.initialize(config.getRoot(), 8 << 20, 512 << 10);
        assertTrue(MediaImages.available("hdd/sedna"));
        MediaImages.initialize(config.getRoot(), 1 << 20, 512 << 10);
        assertFalse(MediaImages.available("hdd/openos2"));
        assertTrue(MediaImages.available("flash/riscv"));
        assertTrue(MediaImages.available("floppy/cpm"));
        MediaImages.initialize(config.getRoot(), 0, 256 << 10);
        assertTrue(MediaImages.available("hdd/openos2"));
        assertFalse(MediaImages.available("floppy/cpm"));
        assertEquals(256 << 20, MediaImages.capacityLimit(0));
        assertEquals(256 << 20, MediaImages.capacityLimit(Integer.MAX_VALUE));
    }

    @Test
    public void bootExamplesFollowCompleteServerCatalogsAndCapacityLimits() throws IOException {
        boolean previous = Recipes.clientLinuxAvailable();
        try {
            MediaImages.initialize(config.getRoot(), 1 << 20, 512 << 10);
            assertFalse(Recipes.clientComputerAvailable(false, false));
            assertTrue(Recipes.clientComputerAvailable(true, false));
            MediaImages.initialize(config.getRoot(), 0, 256 << 10);
            assertTrue(Recipes.clientComputerAvailable(false, false));
            assertFalse(Recipes.clientComputerAvailable(true, false));
            initialize();
            List<MediaImages.Descriptor> server = MediaImages.localImages();
            Recipes.setClientLinuxAvailable(true);
            MediaImages.setRemote(new MediaCatalog().decode(MediaCatalog.encode(server, 0)));
            assertTrue(Recipes.clientComputerAvailable(false, true));
            assertTrue(Recipes.clientComputerAvailable(false, false));
            assertTrue(Recipes.clientComputerAvailable(true, false));
            server.removeIf(image -> "flash".equals(image.medium));
            MediaImages.setRemote(new MediaCatalog().decode(MediaCatalog.encode(server, 0)));
            assertTrue(Recipes.clientLinuxAvailable());
            assertFalse(Recipes.clientComputerAvailable(false, true));
            assertFalse(Recipes.clientComputerAvailable(false, false));
            assertFalse(Recipes.clientComputerAvailable(true, false));
            server.clear();
            MediaImages.setRemote(new MediaCatalog().decode(MediaCatalog.encode(server, 0)));
            assertFalse(Recipes.clientLinuxAvailable());
            assertNotNull(MediaImages.describeLocal("flash/riscv"));
        } finally {
            Recipes.setClientLinuxAvailable(previous);
        }
    }

    @Test
    public void reloadPublishesOneCompleteCatalogAndKeepsTheOldOneOnFailure() throws IOException {
        initialize();
        long version = MediaImages.catalogVersion();
        String id = "example:block_devices/hdd/depot.bin";
        Path json = write("data/example/block_devices/hdd/depot.json", "{\"name\":\"Depot\"}");
        Path image = write("data/example/block_devices/hdd/depot.bin", new byte[] { 1, 2 });
        List<MediaImages.Descriptor> scanned = MediaImages.scan();
        assertFalse(MediaImages.available(id));
        assertEquals(version, MediaImages.catalogVersion());
        MediaImages.publish(scanned);
        assertEquals("Depot", MediaImages.describe(id).name);
        assertArrayEquals(new byte[] { 1, 2 }, MediaImages.read(id));
        long updated = MediaImages.catalogVersion();
        assertNotEquals(version, updated);
        Files.write(json, new byte[] { '[' });
        assertThrows(IOException.class, MediaImages::scan);
        assertEquals(updated, MediaImages.catalogVersion());
        assertEquals("Depot", MediaImages.describe(id).name);
        assertArrayEquals(new byte[] { 1, 2 }, MediaImages.read(id));
        Files.delete(json);
        Files.delete(image);
        MediaImages.publish(MediaImages.scan());
        assertFalse(MediaImages.available(id));
        assertNotEquals(updated, MediaImages.catalogVersion());
    }

    @Test
    public void aSameLengthReplacementRequiresReloadBeforeFirstUse() throws IOException {
        write("data/sample/block_devices/hdd/system.json", "{}");
        Path image = write("data/sample/block_devices/hdd/system.bin", new byte[] { 1, 2 });
        String id = "sample:block_devices/hdd/system.bin";
        initialize();
        Files.write(image, new byte[] { 2, 1 });
        Files.setLastModifiedTime(image, FileTime.fromMillis(10_000));
        assertThrows(IOException.class, () -> MediaImages.read(id));
        MediaImages.publish(MediaImages.scan());
        assertArrayEquals(new byte[] { 2, 1 }, MediaImages.read(id));
    }

    @Test
    public void catalogPublishesOnlyCompletePagesAndNeverExposesImageData() throws IOException {
        initialize();
        List<MediaImages.Descriptor> entries = new ArrayList<>();
        char[] chars = new char[128];
        Arrays.fill(chars, '盘');
        for (int i = 0; i < 50; i++) {
            entries.add(
                new MediaImages.Descriptor(
                    "remote:block_devices/hdd/test" + i + ".bin",
                    new String(chars),
                    "green",
                    512,
                    true,
                    () -> { throw new AssertionError("Network accessed disk"); }));
        }
        byte[] first = MediaCatalog.encode(entries, 0);
        byte[] last = MediaCatalog.encode(entries, MediaCatalog.PAGE_SIZE);
        assertTrue(first.length < MediaCatalog.MAX_BYTES);
        MediaCatalog catalog = new MediaCatalog();
        assertThrows(IOException.class, () -> catalog.decode(last));
        assertNull(catalog.decode(first));
        Map<String, MediaImages.Descriptor> remote = catalog.decode(last);
        assertEquals(50, remote.size());
        MediaImages.setRemote(remote);
        long version = MediaImages.catalogVersion();
        assertNull(catalog.decode(first));
        assertEquals(version, MediaImages.catalogVersion());
        Map<String, MediaImages.Descriptor> second = catalog.decode(MediaCatalog.encode(MediaImages.localImages(), 0));
        assertFalse(second.containsKey(entries.get(0).id));
        assertEquals(50, remote.size());
        assertEquals(
            50,
            MediaImages.customImages()
                .size());
        assertFalse(MediaImages.available("hdd/openos2"));
        assertEquals(2097152, MediaImages.describeLocal("hdd/openos2").size);
        assertNull(MediaImages.describeLocal(entries.get(0).id));
        assertEquals(2097152, MediaImages.read("hdd/openos2").length);
        assertThrows(IOException.class, () -> MediaImages.read(entries.get(0).id));
        MediaImages.setRemote(second);
        assertNotEquals(version, MediaImages.catalogVersion());
        assertTrue(MediaImages.available("hdd/openos2"));
        MediaImages.setRemote(null);
        assertTrue(MediaImages.available("hdd/openos2"));
        assertTrue(
            MediaImages.customImages()
                .isEmpty());
    }

    @Test
    public void catalogRejectsDuplicateEntriesAndTruncatedPages() throws IOException {
        initialize();
        List<MediaImages.Descriptor> entries = MediaImages.localImages();
        byte[] page = MediaCatalog.encode(entries, 0);
        assertThrows(IOException.class, () -> new MediaCatalog().decode(Arrays.copyOf(page, page.length - 1)));
        entries.add(entries.get(0));
        assertThrows(IOException.class, () -> new MediaCatalog().decode(MediaCatalog.encode(entries, 0)));
        assertThrows(IOException.class, () -> new MediaCatalog().decode(new byte[MediaCatalog.MAX_BYTES + 1]));
        entries.clear();
        entries.add(
            new MediaImages.Descriptor("remote:block_devices/hdd/test.bin", "test", "", Integer.MAX_VALUE, true, null));
        assertThrows(IOException.class, () -> new MediaCatalog().decode(MediaCatalog.encode(entries, 0)));
    }

    private static void checkImage(String id, int size, String hash) throws IOException {
        byte[] data = MediaImages.read(id);
        assertEquals(size, data.length);
        assertEquals(
            hash,
            Hashing.sha256()
                .hashBytes(data)
                .toString());
        assertArrayEquals(data, MediaImages.read("oc2:block_devices/" + id + ".bin"));
    }

    private Path write(String file, String text) throws IOException {
        return write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private Path write(String file, byte[] data) throws IOException {
        Path location = config.getRoot()
            .toPath()
            .resolve("oc2")
            .resolve(file);
        Files.createDirectories(location.getParent());
        return Files.write(location, data);
    }

    private static int entry(byte[] image, String name) {
        for (int i = 8192; i < 12288; i += 32) {
            if (image[i] == 0 && name.equals(new String(image, i + 1, 11, StandardCharsets.US_ASCII))) return i;
        }
        return -1;
    }

    private static byte[] contents(byte[] image, String name) {
        int at = entry(image, name);
        assertTrue("Missing CP/M file " + name, at >= 0);
        byte[] result = new byte[(image[at + 15] & 0xFF) * 128];
        for (int i = 0; i < result.length; i += 2048) {
            int block = image[at + 16 + i / 2048] & 0xFF;
            System.arraycopy(image, 8192 + block * 2048, result, i, Math.min(2048, result.length - i));
        }
        return result;
    }
}
