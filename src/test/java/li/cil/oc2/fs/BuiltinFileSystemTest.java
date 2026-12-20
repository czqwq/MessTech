/* SPDX-License-Identifier: MIT */

package li.cil.oc2.fs;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import li.cil.sedna.fs.FileHandle;
import li.cil.sedna.fs.FileMode;
import li.cil.sedna.fs.FileSystem;
import li.cil.sedna.fs.Path;

public class BuiltinFileSystemTest {

    @Rule
    public final TemporaryFolder config = new TemporaryFolder();

    @Test
    public void highestOrderWinsAndDirectoriesMergeWithoutExposingHostFiles() throws IOException {
        java.nio.file.Path packs = config.newFolder("oc2", "data", "sample", "file_systems")
            .toPath();
        Files.write(packs.resolve("a.json"), "{\"order\":5}".getBytes(UTF_8));
        Files.write(packs.resolve("a.zip"), archive("./bin/测试.lua", "high".getBytes(UTF_8)));
        Files.write(packs.resolve("z.json"), "{}".getBytes(UTF_8));
        Files.write(packs.resolve("z.zip"), archive("bin/测试.lua", "low".getBytes(UTF_8)));
        Files.write(packs.resolve("orphan.zip"), archive("orphan", new byte[0]));
        Files.write(packs.resolve("private"), new byte[0]);
        FileSystem fs = BuiltinFileSystem.load(config.getRoot());
        Path bin = fs.getRoot()
            .resolve("bin");
        assertTrue(fs.exists(bin.resolve("lsdev.lua")));
        assertFalse(
            fs.exists(
                fs.getRoot()
                    .resolve("private")));
        assertFalse(
            fs.exists(
                fs.getRoot()
                    .resolve("orphan")));
        try (FileHandle dir = fs.open(bin, FileMode.READ)) {
            assertEquals(
                1,
                dir.readdir()
                    .stream()
                    .filter(entry -> entry.name.equals("测试.lua"))
                    .count());
        }
        try (FileHandle script = fs.open(bin.resolve("测试.lua"), FileMode.READ)) {
            ByteBuffer data = ByteBuffer.allocate(4);
            assertEquals(4, script.read(0, data));
            assertEquals("high", new String(data.array(), UTF_8));
            assertEquals(0, script.read(Long.MAX_VALUE, ByteBuffer.allocate(1)));
            assertThrows(IOException.class, () -> script.read(-1, ByteBuffer.allocate(1)));
        }
    }

    @Test
    public void neitherOpenFlagsNorAnExistingHandleCanWrite() throws IOException {
        FileSystem fs = BuiltinFileSystem.load(config.getRoot());
        Path script = fs.getRoot()
            .resolve("bin")
            .resolve("lsdev.lua");
        assertTrue(fs.isReadable(script));
        assertTrue(fs.isExecutable(script));
        assertFalse(fs.isWritable(script));
        assertThrows(IOException.class, () -> fs.open(script, FileMode.WRITE));
        assertThrows(IOException.class, () -> fs.open(script, FileMode.TRUNCATE));
        assertThrows(IOException.class, () -> fs.create(script, FileMode.READ));
        assertThrows(IOException.class, () -> fs.rename(script, fs.getRoot()));
        assertThrows(IOException.class, () -> fs.unlink(script));
        assertThrows(IOException.class, () -> fs.mkdir(script));
        try (FileHandle handle = fs.open(script, FileMode.READ)) {
            assertThrows(IOException.class, () -> handle.write(0, ByteBuffer.allocate(1)));
        }
    }

    @Test
    public void invalidNamesAndOversizedInflatedFilesRejectTheWholeLayer() throws IOException {
        String longName = String.join("", java.util.Collections.nCopies(86, "测"));
        for (String name : Arrays.asList("../secret", "/root", "dir/../x", "a//b", "C:/file", "a\\b", longName)) {
            byte[] zip = archive(name, new byte[0]);
            assertThrows(IOException.class, () -> new LayerReader().readArchive(new ByteArrayInputStream(zip)));
        }
        byte[] zip = archive("compressed", new byte[4 * 1024 * 1024 + 1]);
        assertThrows(IOException.class, () -> new LayerReader().readArchive(new ByteArrayInputStream(zip)));
    }

    private static byte[] archive(String name, byte[] contents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("first"));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(name));
            zip.write(contents);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
