/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import li.cil.sedna.fs.DirectoryEntry;
import li.cil.sedna.fs.FileHandle;
import li.cil.sedna.fs.FileMode;
import li.cil.sedna.fs.FileSystem;
import li.cil.sedna.fs.FileSystemStats;
import li.cil.sedna.fs.FileType;
import li.cil.sedna.fs.Path;

/**
 * The complete 9P export is an in-memory snapshot shared by all RISC-V boards. Guest paths are looked up only
 * in this tree. Open handles carry no cursor, so a saved fid can be reopened by Sedna without a host file handle.
 */
final class ReadOnlyFileSystem implements FileSystem {

    private final Node root = new Node(null);
    private long nodes;
    private long blocks;

    /** Layers arrive in increasing priority. A file hides any lower subtree with the same name. */
    ReadOnlyFileSystem(List<Map<String, byte[]>> layers) {
        for (Map<String, byte[]> layer : layers) {
            layer.forEach(this::insert);
        }
        index(root);
    }

    private void insert(String name, byte[] data) {
        String[] parts = name.split("/");
        Node parent = root;
        for (int i = 0; i < parts.length; i++) {
            boolean file = i == parts.length - 1 && data != null;
            Node child = parent.children.get(parts[i]);
            if (file || child == null || !child.isDirectory()) {
                child = new Node(file ? data : null);
                parent.children.put(parts[i], child);
            }
            parent = child;
        }
    }

    /** Stable directory order and 9P ids across restarts with the same packs. */
    private void index(Node node) {
        node.id = ++nodes;
        if (!node.isDirectory()) {
            blocks += (node.size() + 511) / 512;
            return;
        }
        List<DirectoryEntry> entries = new ArrayList<>(node.children.size());
        node.children.forEach((name, child) -> {
            DirectoryEntry entry = new DirectoryEntry();
            entry.name = name;
            entry.type = child.isDirectory() ? FileType.DIRECTORY : FileType.FILE;
            entries.add(entry);
            index(child);
        });
        node.entries = Collections.unmodifiableList(entries);
    }

    private Node lookup(Path path) {
        Node node = root;
        for (String part : path.getParts()) {
            if (part == null || !node.isDirectory()) return null;
            node = node.children.get(part);
            if (node == null) return null;
        }
        return node;
    }

    private Node require(Path path) throws IOException {
        Node node = lookup(path);
        if (node == null) throw new NoSuchFileException(path.toString());
        return node;
    }

    @Override
    public FileSystemStats statfs() {
        FileSystemStats stats = new FileSystemStats();
        stats.blockSize = 512;
        stats.blockCount = blocks;
        stats.fileCount = nodes;
        return stats;
    }

    @Override
    public long getUniqueId(Path path) throws IOException {
        return require(path).id;
    }

    @Override
    public boolean exists(Path path) {
        return lookup(path) != null;
    }

    @Override
    public boolean isDirectory(Path path) {
        Node node = lookup(path);
        return node != null && node.isDirectory();
    }

    @Override
    public boolean isWritable(Path path) {
        return false;
    }

    @Override
    public boolean isReadable(Path path) {
        return exists(path);
    }

    @Override
    public boolean isExecutable(Path path) {
        return exists(path);
    }

    @Override
    public BasicFileAttributes getAttributes(Path path) throws IOException {
        return require(path);
    }

    @Override
    public FileHandle open(Path path, int flags) throws IOException {
        if ((flags & (FileMode.WRITE | FileMode.TRUNCATE)) != 0) throw new AccessDeniedException(path.toString());
        return require(path);
    }

    @Override
    public FileHandle create(Path path, int flags) throws IOException {
        throw new AccessDeniedException(path.toString());
    }

    @Override
    public void mkdir(Path path) throws IOException {
        throw new AccessDeniedException(path.toString());
    }

    @Override
    public void unlink(Path path) throws IOException {
        throw new AccessDeniedException(path.toString());
    }

    @Override
    public void rename(Path oldPath, Path newPath) throws IOException {
        throw new AccessDeniedException(oldPath.toString());
    }

    private static final class Node implements FileHandle, BasicFileAttributes {

        private static final FileTime EPOCH = FileTime.fromMillis(0);
        private final byte[] data;
        private final Map<String, Node> children;
        private List<DirectoryEntry> entries;
        private long id;

        Node(byte[] data) {
            this.data = data;
            this.children = data == null ? new TreeMap<>() : Collections.emptyMap();
        }

        @Override
        public int read(long offset, ByteBuffer buffer) throws IOException {
            if (offset < 0 || isDirectory()) throw new IOException("Invalid file read");
            if (offset >= data.length) return 0;
            int count = Math.min(buffer.remaining(), data.length - (int) offset);
            buffer.put(data, (int) offset, count);
            return count;
        }

        @Override
        public int write(long offset, ByteBuffer buffer) throws IOException {
            throw new AccessDeniedException("builtin");
        }

        @Override
        public List<DirectoryEntry> readdir() throws IOException {
            if (!isDirectory()) throw new NotDirectoryException("builtin");
            return entries;
        }

        @Override
        public void close() {}

        @Override
        public FileTime lastModifiedTime() {
            return EPOCH;
        }

        @Override
        public FileTime lastAccessTime() {
            return EPOCH;
        }

        @Override
        public FileTime creationTime() {
            return EPOCH;
        }

        @Override
        public boolean isRegularFile() {
            return data != null;
        }

        @Override
        public boolean isDirectory() {
            return data == null;
        }

        @Override
        public boolean isSymbolicLink() {
            return false;
        }

        @Override
        public boolean isOther() {
            return false;
        }

        @Override
        public long size() {
            return data == null ? 0 : data.length;
        }

        @Override
        public Object fileKey() {
            return id;
        }
    }
}
