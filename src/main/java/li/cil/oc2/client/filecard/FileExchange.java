/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.filecard;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

import li.cil.oc2.filecard.FileCard;
import li.cil.oc2.filecard.TransferPacket;

/** Client-only directory boundary. No path, directory listing or rejected name is ever sent to the server. */
final class FileExchange {

    static final int LIST_LIMIT = 512;
    private static final LinkOption NO_LINK = LinkOption.NOFOLLOW_LINKS;

    static final class Entry {

        final String name;
        final int size;
        private final Path original;
        private final BasicFileAttributes attributes;

        private Entry(Path original, BasicFileAttributes attributes) {
            this.original = original;
            this.name = original.getFileName()
                .toString();
            this.size = (int) attributes.size();
            this.attributes = attributes;
        }

        private void verify(Path path) throws IOException {
            BasicFileAttributes current = Files.readAttributes(path, BasicFileAttributes.class, NO_LINK);
            if (!path.equals(original) || !current.isRegularFile()
                || current.isOther()
                || current.size() != size
                || !current.lastModifiedTime()
                    .equals(attributes.lastModifiedTime())
                || !Objects.equals(current.fileKey(), attributes.fileKey())) {
                throw new IOException("selected file changed");
            }
        }
    }

    private final Path game;

    FileExchange(Path game) {
        this.game = game;
    }

    private static Path directory(Path parent, String name) throws IOException {
        Path child = parent.resolve(name);
        try {
            Files.createDirectory(child);
        } catch (FileAlreadyExistsException existing) {
            // Validate existing entries as well, including symbolic links and Windows junctions.
        }
        BasicFileAttributes attrs = Files.readAttributes(child, BasicFileAttributes.class, NO_LINK);
        if (!attrs.isDirectory() || attrs.isOther() || attrs.isSymbolicLink() || !child.equals(child.toRealPath())) {
            throw new IOException("invalid exchange directory");
        }
        return child;
    }

    private Path root(String direction) throws IOException {
        return directory(directory(game.toRealPath(), "oc2"), direction);
    }

    /** Called only when the user explicitly opens the picker. */
    List<Entry> list() throws IOException {
        List<Entry> files = new ArrayList<>();
        try (DirectoryStream<Path> paths = Files.newDirectoryStream(root("import"))) {
            for (Path path : paths) {
                String name = path.getFileName()
                    .toString();
                if (!TransferPacket.validName(name)) continue;
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(path, BasicFileAttributes.class, NO_LINK);
                } catch (IOException ignored) {
                    continue;
                }
                if (!attrs.isRegularFile() || attrs.isOther() || attrs.size() > FileCard.MAX_SIZE) continue;
                files.add(new Entry(path, attrs));
                if (files.size() >= LIST_LIMIT) break;
            }
        }
        files.sort(Comparator.comparing(e -> e.name, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    /** Open only the selected entry, reject changes between selection and confirmation, and bound the read. */
    byte[] read(Entry selected) throws IOException {
        Path path = root("import").resolve(selected.name);
        selected.verify(path);
        byte[] data = new byte[selected.size];
        try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ, NO_LINK)) {
            ByteBuffer output = ByteBuffer.wrap(data);
            while (output.hasRemaining()) {
                if (channel.read(output) <= 0) throw new IOException("truncated file");
            }
            if (channel.size() != data.length) throw new IOException("file grew");
            selected.verify(path);
        }
        return data;
    }

    void save(String name, byte[] bytes) throws IOException {
        save(name, bytes, () -> false);
    }

    /**
     * Stage the download on the same volume. A failed write, disconnect or closed picker must not leave a
     * partial file under the chosen name. Never pass REPLACE_EXISTING or ATOMIC_MOVE (which may replace).
     */
    void save(String name, byte[] bytes, BooleanSupplier canceled) throws IOException {
        if (!TransferPacket.validName(name) || bytes.length > FileCard.MAX_SIZE) {
            throw new IOException("invalid download");
        }
        if (canceled.getAsBoolean()) throw new IOException("transfer closed");
        Path exports = root("export");
        Path target = exports.resolve(name);
        Path stage = Files.createTempFile(exports, ".oc2-", ".tmp");
        try {
            try (SeekableByteChannel channel = Files.newByteChannel(stage, StandardOpenOption.WRITE, NO_LINK)) {
                ByteBuffer input = ByteBuffer.wrap(bytes);
                while (input.hasRemaining()) {
                    if (channel.write(input) <= 0) throw new IOException("short write");
                }
            }
            if (canceled.getAsBoolean() || !root("export").equals(exports)) throw new IOException("transfer closed");
            try {
                // Link creation is exclusive even if two clients save simultaneously into the same folder.
                Files.createLink(target, stage);
            } catch (FileAlreadyExistsException occupied) {
                throw occupied;
            } catch (UnsupportedOperationException | java.nio.file.FileSystemException unavailable) {
                // Non-linking file systems (e.g. FAT) still support a move without replacement.
                Files.move(stage, target);
            }
        } finally {
            Files.deleteIfExists(stage);
        }
    }
}
