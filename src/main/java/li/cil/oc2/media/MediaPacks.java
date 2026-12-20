/* SPDX-License-Identifier: MIT */
package li.cil.oc2.media;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.google.common.hash.Hashing;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import li.cil.oc2.media.MediaImages.Descriptor;

/** Forge 1.7.10 has no data packs. Index only files placed by the administrator under config/oc2/data. */
final class MediaPacks {

    private static final String LINUX_ARCHIVE = "sedna-buildroot-0.2.12.jar";
    private static final int LINUX_SIZE = 8 * 1024 * 1024;
    private static final String LINUX_SHA256 = "5e6763531fad446f0514ca9462182c214630d1603d747c84d7595ac30da4bf3c";
    private static final Pattern IMAGE = Pattern
        .compile("([a-z0-9._-]+)/(block_devices/(hdd|flash|floppy)/[a-z0-9._/-]+)\\.json");
    static final Pattern COLOR = Pattern.compile(
        "white|orange|magenta|light_blue|yellow|lime|pink|gray|light_gray|cyan|purple|blue|brown|green|red|black");
    static final int MAX_FILES = 4096;
    private final Path root;
    private final List<Path> images = new ArrayList<>();
    private final List<Path> cpm = new ArrayList<>();

    MediaPacks(Path root) {
        this.root = root;
        if (!Files.isDirectory(root, NOFOLLOW_LINKS)) return;
        try (Stream<Path> paths = Files.walk(root, 10)) {
            List<Path> files = paths.filter(path -> Files.isRegularFile(path, NOFOLLOW_LINKS))
                .filter(this::isMediaFile)
                .limit(MAX_FILES + 1)
                .sorted(Comparator.comparing(this::relative))
                .collect(Collectors.toList());
            if (files.size() > MAX_FILES) {
                MediaImages.LOG.warn("Too many OC2 media files under {}, limit is {}", root, MAX_FILES);
                return;
            }
            for (Path file : files) {
                if (root.relativize(file)
                    .getName(1)
                    .toString()
                    .equals("cpm")) cpm.add(file);
                else images.add(file);
            }
        } catch (IOException | UncheckedIOException e) {
            MediaImages.LOG.warn("Cannot scan OC2 media under " + root, e);
        }
    }

    private String relative(Path path) {
        return root.relativize(path)
            .toString()
            .replace(File.separatorChar, '/');
    }

    private boolean isMediaFile(Path path) {
        Path name = root.relativize(path);
        if (name.getNameCount() < 3) return false;
        String type = name.getName(1)
            .toString();
        return type.equals("cpm") || (type.equals("block_devices") && name.toString()
            .endsWith(".json"));
    }

    void addImages(Map<String, Descriptor> entries, int maxCapacity, int floppySize) {
        for (Path file : images) {
            try {
                Matcher match = IMAGE.matcher(relative(file));
                if (!match.matches()) throw new IOException("Invalid OC2 media descriptor path");
                String id = match.group(1) + ":" + match.group(2) + ".bin";
                if (id.length() > 256) throw new IOException("Image identifier exceeds 256 characters");
                String medium = match.group(3);
                // Zero disables the administrator's per-blob cap. The VM still reserves the full backing array.
                int limit = maxCapacity > 0 ? maxCapacity : Integer.MAX_VALUE - 8;
                if (medium.equals("flash")) limit = Math.min(limit, 8192);
                if (medium.equals("floppy")) limit = Math.min(limit, floppySize);
                entries.put(id, loadDescriptor(file, id, limit));
            } catch (IOException | IllegalStateException e) {
                MediaImages.LOG.warn("Skipping OC2 image {}: {}", file, e.getMessage());
            }
        }
    }

    private static Descriptor loadDescriptor(Path file, String id, int limit) throws IOException {
        String path = file.getFileName()
            .toString();
        Path binary = file.resolveSibling(path.substring(0, path.length() - 5) + ".bin");
        if (!Files.isRegularFile(binary, NOFOLLOW_LINKS)) throw new IOException("Missing image " + binary);
        long length = Files.size(binary);
        if (length <= 0 || length > limit) throw new IOException("Expected image size between 1 and " + limit);

        String name = "???";
        String color = "";
        try (InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS);
            JsonReader json = new JsonReader(
                new StringReader(new String(MediaImages.readLimited(input, 4096), StandardCharsets.UTF_8)))) {
            json.beginObject();
            while (json.hasNext()) {
                String key = json.nextName();
                if (key.equals("name")) name = json.nextString();
                else if (key.equals("color")) color = json.nextString();
                else json.skipValue();
            }
            json.endObject();
            if (json.peek() != JsonToken.END_DOCUMENT || name.length() > 128) {
                throw new IOException("Invalid or oversized OC2 descriptor");
            }
        }
        if (!COLOR.matcher(color)
            .matches()) color = "";
        int size = (int) length;
        return new Descriptor(id, name, color, size, true, () -> {
            try (InputStream input = Files.newInputStream(binary, NOFOLLOW_LINKS)) {
                return MediaImages.readExactly(input, size);
            }
        });
    }

    void addCpmFiles(byte[] disk) {
        for (Path file : cpm) {
            try (InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                CpmImage.addFile(
                    disk,
                    file.getFileName()
                        .toString(),
                    MediaImages.readLimited(input, CpmImage.MAX_FILE_SIZE));
            } catch (IOException e) {
                MediaImages.LOG.warn("Skipping OC2 CP/M file {}: {}", file, e.getMessage());
            }
        }
    }

    /** The optional Buildroot distribution is read as data only, never added to the class path. */
    static void addLinux(Path directory, Map<String, Descriptor> entries) {
        Path raw = directory.resolve("hdd/sedna.bin");
        Path archive = directory.resolve(LINUX_ARCHIVE);
        try {
            byte[] data;
            if (Files.isRegularFile(raw, NOFOLLOW_LINKS)) {
                try (InputStream input = Files.newInputStream(raw, NOFOLLOW_LINKS)) {
                    data = MediaImages.readExactly(input, LINUX_SIZE);
                }
            } else if (Files.isRegularFile(archive, NOFOLLOW_LINKS)) {
                if (Files.size(archive) > LINUX_SIZE) throw new IOException("Buildroot archive too large");
                try (ZipFile zip = new ZipFile(archive.toFile())) {
                    ZipEntry entry = zip.getEntry("generated/rootfs.ext2");
                    if (entry == null || entry.getSize() != LINUX_SIZE)
                        throw new IOException("Missing 8 MiB rootfs.ext2");
                    try (InputStream input = zip.getInputStream(entry)) {
                        data = MediaImages.readExactly(input, LINUX_SIZE);
                    }
                }
            } else return;
            if (!Hashing.sha256()
                .hashBytes(data)
                .toString()
                .equals(LINUX_SHA256)) {
                throw new IOException("The rootfs.ext2 contents do not match " + LINUX_ARCHIVE);
            }
            entries.put(
                MediaImages.LINUX,
                new Descriptor(MediaImages.LINUX, "Sedna Linux", "green", LINUX_SIZE, false, data::clone));
        } catch (IOException e) {
            MediaImages.LOG.warn("Cannot load optional Sedna Linux disk under " + directory, e);
        }
    }
}
