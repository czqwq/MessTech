/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.io.ByteStreams;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import li.cil.sedna.api.memory.MemoryMap;
import li.cil.sedna.device.virtio.VirtIOFileSystemDevice;
import li.cil.sedna.fs.FileSystem;

/** OC2's RISC-V 9P mount. Forge 1.7.10 reads server data packs from config/oc2/data at startup. */
public final class BuiltinFileSystem {

    private static final Logger LOG = LogManager.getLogger("oc2/FileSystems");
    private static final int MAX_DESCRIPTORS = 64;
    private static final int MAX_DESCRIPTOR_BYTES = 4096;
    private static final int MAX_SCAN_ENTRIES = 8192;
    private static volatile FileSystem snapshot = new ReadOnlyFileSystem(Collections.emptyList());

    private BuiltinFileSystem() {}

    public static void initialize(File configDir) {
        snapshot = load(configDir);
    }

    static FileSystem load(File configDir) {
        List<Layer> layers = new ArrayList<>();
        try {
            layers.add(new Layer("oc2/scripts", 0, scripts()));
        } catch (IOException | RuntimeException e) {
            LOG.error("Failed to load the bundled OC2 guest scripts", e);
        }

        try {
            Path data = configDir.toPath()
                .toRealPath()
                .resolve("oc2/data");
            if (safeDirectory(data)) loadPacks(data, layers);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Failed to scan OC2 file system layers", e);
        }

        layers.sort(
            Comparator.comparingInt(Layer::order)
                .thenComparing(Layer::id));
        List<Map<String, byte[]>> contents = new ArrayList<>();
        for (Layer layer : layers) contents.add(layer.files);
        LOG.info("Loaded {} OC2 guest file system layer(s)", contents.size());
        return new ReadOnlyFileSystem(contents);
    }

    public static VirtIOFileSystemDevice create(MemoryMap memory) {
        // Per-board 9P server and fid table. Only the read-only file tree is shared.
        return new VirtIOFileSystemDevice(memory, "builtin", snapshot, 32);
    }

    private static Map<String, byte[]> scripts() throws IOException {
        // The packaged scripts have a separate budget. Broken user packs cannot exhaust it.
        LayerReader reader = new LayerReader();
        try (InputStream input = BuiltinFileSystem.class.getResourceAsStream("/assets/oc2/scripts.zip")) {
            if (input != null) return reader.readArchive(input);
        }

        // IDE runs can put the unpackaged resource directory directly on the class path.
        URL root = BuiltinFileSystem.class.getResource("/assets/oc2/scripts/");
        if (root == null || !"file".equals(root.getProtocol())) throw new IOException("Missing OC2 scripts.zip");
        Path scripts = Paths.get(URI.create(root.toExternalForm()))
            .toAbsolutePath()
            .normalize();
        if (!safeDirectory(scripts)) throw new IOException("Invalid OC2 script directory");
        return reader.readResources(scripts);
    }

    private static void loadPacks(Path data, List<Layer> layers) throws IOException {
        List<Path> descriptors = new ArrayList<>();
        int remaining = MAX_SCAN_ENTRIES;
        try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(data)) {
            for (Path namespace : namespaces) {
                if (--remaining < 0) throw new IOException("Too many OC2 data pack entries");
                Path directory = namespace.resolve("file_systems");
                if (!safeDirectory(namespace) || !safeDirectory(directory)) continue;
                try (Stream<Path> files = Files.walk(directory, 16)) {
                    Iterator<Path> entries = files.iterator();
                    while (entries.hasNext()) {
                        if (--remaining < 0) throw new IOException("Too many OC2 data pack entries");
                        Path path = entries.next();
                        if (!path.getFileName()
                            .toString()
                            .endsWith(".json") || !safeFile(path)) continue;
                        if (descriptors.size() >= MAX_DESCRIPTORS) throw new IOException("Too many OC2 file systems");
                        descriptors.add(path);
                    }
                }
            }
        }
        Collections.sort(descriptors);
        LayerReader reader = new LayerReader();
        for (Path descriptor : descriptors) {
            try {
                String name = descriptor.getFileName()
                    .toString();
                Path zip = descriptor.resolveSibling(name.substring(0, name.length() - 5) + ".zip");
                if (!safeFile(zip)) throw new IOException("Missing or invalid archive " + zip);
                int order = readOrder(descriptor);
                Map<String, byte[]> files = reader.readPack(zip);
                if (!files.isEmpty()) {
                    Path relative = data.relativize(descriptor);
                    String id = relative.getName(0) + "/"
                        + relative.subpath(2, relative.getNameCount())
                            .toString()
                            .replace(File.separatorChar, '/');
                    layers.add(new Layer(id.substring(0, id.length() - 5), order, files));
                }
            } catch (IOException | RuntimeException e) {
                // A failed layer is never partially added.
                LOG.warn("Ignoring OC2 file system descriptor " + descriptor, e);
            }
        }
    }

    private static int readOrder(Path path) throws IOException {
        if (Files.size(path) > MAX_DESCRIPTOR_BYTES) throw new IOException("Oversized OC2 file system descriptor");
        try (InputStream raw = Files.newInputStream(path, NOFOLLOW_LINKS);
            JsonReader json = new JsonReader(
                new InputStreamReader(ByteStreams.limit(raw, MAX_DESCRIPTOR_BYTES), StandardCharsets.UTF_8))) {
            int order = 0;
            json.beginObject();
            while (json.hasNext()) {
                if ("order".equals(json.nextName())) {
                    if (json.peek() != JsonToken.NUMBER) throw new IOException("Expected a numeric layer order");
                    order = json.nextInt();
                } else {
                    json.skipValue();
                }
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing data in layer descriptor");
            return order;
        }
    }

    private static boolean safeDirectory(Path path) throws IOException {
        return Files.isDirectory(path, NOFOLLOW_LINKS) && path.equals(path.toRealPath());
    }

    static boolean safeFile(Path path) throws IOException {
        return Files.isRegularFile(path, NOFOLLOW_LINKS) && path.equals(path.toRealPath());
    }

    private record Layer(String id, int order, Map<String, byte[]> files) {}
}
