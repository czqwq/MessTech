/* SPDX-License-Identifier: MIT */
package li.cil.oc2.media;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.io.ByteStreams;

import li.cil.oc2.Config;

/** Read-only templates for newly initialized media. Persistent, writable device data lives in world storage. */
public final class MediaImages {

    static final Logger LOG = LogManager.getLogger("oc2-media");
    static final String LINUX = "oc2:block_devices/hdd/sedna.bin";
    static final String CPM = "oc2:block_devices/floppy/cpm.bin";
    private static final String OPEN_OS = "oc2:block_devices/hdd/openos2.bin";
    private static final String RISCV = "oc2:block_devices/flash/riscv.bin";
    private static final String Z80 = "oc2:block_devices/flash/z80.bin";
    private static final String ASSETS = "/assets/oc2/media/";
    private static final String[] CPM_FILES = { "ocapi.inc", "redstn.z80", "redwait.z80", "serchat.z80" };
    private static volatile Map<String, Descriptor> images = Collections.emptyMap();
    private static volatile Map<String, Descriptor> remote;
    private static final AtomicLong CATALOG_VERSION = new AtomicLong();
    private static volatile File configuration;

    private MediaImages() {}

    /** Called at pre-init with Forge's mod configuration directory. No downloading or class loading from data packs. */
    public static void initialize(File configDir) {
        initialize(configDir, Config.maxBlobCapacity, Config.floppySize);
    }

    public static int capacityLimit(int configured) {
        return configured > 0 ? Math.min(configured, Config.MEDIA_SIZE_LIMIT) : Config.MEDIA_SIZE_LIMIT;
    }

    static void initialize(File configDir, int maxCapacity, int floppySize) {
        configuration = configDir;
        try {
            images = Collections.unmodifiableMap(scan(configDir, maxCapacity, floppySize, false));
            CATALOG_VERSION.incrementAndGet();
        } catch (IOException e) {
            LOG.error("Cannot initialize OC2 media", e);
        }
    }

    /** Build the replacement off-thread. The current immutable catalog is unchanged until publish is called. */
    static List<Descriptor> scan() throws IOException {
        File config = configuration;
        if (config == null) throw new IOException("OC2 media is not initialized");
        return Collections
            .unmodifiableList(new ArrayList<>(scan(config, Config.maxBlobCapacity, Config.floppySize, true).values()));
    }

    private static Map<String, Descriptor> scan(File configDir, int maxCapacity, int floppySize, boolean strict)
        throws IOException {
        Path root = configDir.toPath()
            .resolve("oc2");
        Map<String, Descriptor> entries = new LinkedHashMap<>();
        bundled(entries, RISCV, "Sedna Firmware", "green", "riscv.bin.gz", 4568);
        bundled(entries, Z80, "CP/M 2.2", "orange", "z80.bin.gz", 1024);
        bundled(entries, OPEN_OS, "OpenOS II", "light_blue", "openos2.img.gz", 2 * 1024 * 1024);
        bundled(entries, LINUX, "Sedna Linux", "green", "sedna.img.gz", MediaPacks.LINUX_SIZE);
        MediaPacks packs = new MediaPacks(root.resolve("data"));
        // The legacy files can only contain an identical image. Do not read 8 MiB twice on old installations.
        if (!entries.containsKey(LINUX)) packs.addLegacyLinux(root.resolve("media"), entries);
        int limit = capacityLimit(maxCapacity);
        packs.addImages(entries, limit, floppySize);
        if (!entries.containsKey(CPM)) {
            try {
                byte[] disk = unpack("cpm.img.gz", CpmImage.IMAGE_SIZE);
                for (String file : CPM_FILES) {
                    try (InputStream input = resource("cpm/" + file)) {
                        CpmImage.addFile(disk, file, readLimited(input, CpmImage.MAX_FILE_SIZE));
                    }
                }
                packs.addCpmFiles(disk);
                entries.put(CPM, new Descriptor(CPM, "CP/M 2.2", "orange", disk.length, false, disk::clone));
            } catch (IOException e) {
                if (strict) throw e;
                LOG.error("Could not compose the bundled CP/M system disk", e);
            }
        }
        if (strict) packs.check();
        // Never offer a recipe whose new disk the storage layer would immediately reject.
        entries.values()
            .removeIf(entry -> entry.size > limit || "floppy".equals(entry.medium) && entry.size > floppySize);
        return entries;
    }

    static void publish(List<Descriptor> scanned) {
        if (scanned.size() > MediaPacks.MAX_FILES + 5) throw new IllegalArgumentException("Oversized OC2 catalog");
        Map<String, Descriptor> entries = new LinkedHashMap<>();
        for (Descriptor entry : scanned) {
            if (entry.source == null || entries.put(entry.id, entry) != null) {
                throw new IllegalArgumentException("Expected unique local OC2 image sources");
            }
        }
        images = Collections.unmodifiableMap(entries);
        CATALOG_VERSION.incrementAndGet();
    }

    /** Allows client-side viewers to refresh on their own thread after a server sends a new catalog. */
    public static long catalogVersion() {
        return CATALOG_VERSION.get();
    }

    public static boolean available(String id) {
        return describe(id) != null;
    }

    static List<Descriptor> localImages() {
        return new ArrayList<>(images.values());
    }

    static void setRemote(Map<String, Descriptor> entries) {
        remote = entries;
        CATALOG_VERSION.incrementAndGet();
    }

    private static Map<String, Descriptor> view() {
        Map<String, Descriptor> current = remote;
        return current != null ? current : images;
    }

    /** Accept both the port's compact NBT and upstream resource identifiers. Never use an item string as a path. */
    public static Descriptor describe(String id) {
        return lookup(view(), id);
    }

    /** Server-side storage must resolve capacities and types from its own readable templates. */
    public static Descriptor describeLocal(String id) {
        return lookup(images, id);
    }

    private static Descriptor lookup(Map<String, Descriptor> table, String id) {
        if (id == null || id.isEmpty() || id.length() > 256) return null;
        if (id.startsWith("oc2:")) {
            id = id.substring(4);
            if (id.indexOf(':') >= 0) return null;
        }
        switch (id) {
            case "riscv":
            case "flash/riscv":
                return table.get(RISCV);
            case "z80":
            case "flash/z80":
                return table.get(Z80);
            case "openos2":
            case "hdd/openos2":
                return table.get(OPEN_OS);
            case "sedna":
            case "hdd/sedna":
                return table.get(LINUX);
            case "cpm":
            case "floppy/cpm":
                return table.get(CPM);
            default:
                return table.get(id.startsWith("block_devices/") ? "oc2:" + id : id);
        }
    }

    public static List<Descriptor> customImages() {
        List<Descriptor> custom = new ArrayList<>();
        for (Descriptor entry : view().values()) {
            if (entry.fromPack) custom.add(entry);
        }
        return Collections.unmodifiableList(custom);
    }

    /** Every successful call returns a private, writable array. Failure must not initialize a blank disk. */
    public static byte[] read(String id) throws IOException {
        // A server's network descriptions never introduce a file or a data source on the client.
        Descriptor descriptor = describeLocal(id);
        if (descriptor == null) throw new FileNotFoundException("Missing OC2 media image: " + id);
        return descriptor.source.read();
    }

    private static void bundled(Map<String, Descriptor> entries, String id, String name, String color, String file,
        int size) {
        if (MediaImages.class.getResource(ASSETS + file) == null) {
            LOG.error("Missing bundled OC2 image {}", file);
            return;
        }
        entries.put(id, new Descriptor(id, name, color, size, false, () -> unpack(file, size)));
    }

    private static byte[] unpack(String file, int size) throws IOException {
        try (InputStream raw = resource(file); InputStream input = new GZIPInputStream(raw)) {
            return readExactly(input, size);
        }
    }

    private static InputStream resource(String file) throws IOException {
        InputStream input = MediaImages.class.getResourceAsStream(ASSETS + file);
        if (input == null) throw new FileNotFoundException(ASSETS + file);
        return input;
    }

    static byte[] readExactly(InputStream input, int length) throws IOException {
        byte[] bytes = new byte[length];
        new DataInputStream(input).readFully(bytes);
        if (input.read() != -1) throw new IOException("Image exceeds expected length " + length);
        return bytes;
    }

    static byte[] readLimited(InputStream input, int limit) throws IOException {
        byte[] bytes = ByteStreams.toByteArray(ByteStreams.limit(input, (long) limit + 1));
        if (bytes.length > limit) throw new IOException("Resource larger than " + limit + " bytes");
        return bytes;
    }

    interface Source {

        byte[] read() throws IOException;
    }

    public static final class Descriptor {

        public final String id;
        public final String medium;
        public final String name;
        public final String color;
        public final int size;
        public final boolean builtin;
        final boolean fromPack;
        private final Source source;

        Descriptor(String id, String name, String color, int size, boolean fromPack, Source source) {
            this.id = id;
            int begin = id.indexOf(':') + ":block_devices/".length();
            this.medium = id.substring(begin, id.indexOf('/', begin));
            this.name = name;
            this.color = color;
            this.size = size;
            this.builtin = id.equals(OPEN_OS) || id.equals(LINUX)
                || id.equals(CPM)
                || id.equals(RISCV)
                || id.equals(Z80);
            this.fromPack = fromPack;
            this.source = source;
        }
    }
}
