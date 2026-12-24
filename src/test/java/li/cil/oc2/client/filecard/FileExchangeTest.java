package li.cil.oc2.client.filecard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import li.cil.oc2.filecard.FileCard;

public class FileExchangeTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void neverOverwriteOrEscapeTheExchangeDirectory() throws IOException {
        Path game = folder.getRoot()
            .toPath();
        FileExchange exchange = new FileExchange(game);
        byte[] file = { 0, -1, 25 };
        exchange.save("程序.lua", file);
        assertThrows(IOException.class, () -> exchange.save("程序.lua", new byte[0]));
        assertThrows(IOException.class, () -> exchange.save("../unsafe", file));
        assertThrows(IOException.class, () -> exchange.save("large", new byte[FileCard.MAX_SIZE + 1]));
        assertFalse(Files.exists(game.resolve("oc2/unsafe")));
        assertArrayEquals(file, Files.readAllBytes(game.resolve("oc2/export/程序.lua")));
    }

    @Test
    public void canceledOrLateConflictingSaveCleansUpTemporaryFile() throws IOException {
        Path game = folder.getRoot()
            .toPath();
        FileExchange exchange = new FileExchange(game);
        Path exports = game.resolve("oc2/export");
        String name = "程序（副本）.lua";
        AtomicInteger checks = new AtomicInteger();
        assertThrows(IOException.class, () -> exchange.save(name, new byte[FileCard.MAX_SIZE], () -> {
            if (checks.incrementAndGet() == 1) return false;
            assertFalse(Files.exists(exports.resolve(name)));
            return true;
        }));
        assertEquals(2, checks.get());
        try (var files = Files.list(exports)) {
            assertEquals(0, files.count());
        }

        checks.set(0);
        byte[] earlier = { 12, 42, -1 };
        assertThrows(IOException.class, () -> exchange.save(name, new byte[0], () -> {
            if (checks.incrementAndGet() == 2) {
                try {
                    exchange.save(name, earlier);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            return false;
        }));
        assertArrayEquals(earlier, Files.readAllBytes(exports.resolve(name)));
        try (var files = Files.list(exports)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    public void onlyReadEligibleUnchangedSelections() throws IOException {
        Path game = folder.getRoot()
            .toPath();
        Path directory = Files.createDirectories(game.resolve("oc2/import"));
        FileExchange exchange = new FileExchange(game);
        Files.createDirectory(directory.resolve("subfolder"));
        Files.write(directory.resolve("large"), new byte[FileCard.MAX_SIZE + 1]);
        Files.write(directory.resolve(".hidden"), new byte[0]);
        Path input = Files.write(directory.resolve("small"), new byte[] { 42 });
        List<FileExchange.Entry> entries = exchange.list();
        assertEquals(1, entries.size());
        assertArrayEquals(new byte[] { 42 }, exchange.read(entries.get(0)));
        Files.write(input, new byte[0]);
        assertThrows(IOException.class, () -> exchange.read(entries.get(0)));
    }

    @Test
    public void rejectLinkedDirectoriesAndFiles() throws IOException {
        Path game = folder.getRoot()
            .toPath();
        Path outside = Files.createDirectory(game.resolve("elsewhere"));
        Path oc2 = Files.createDirectory(game.resolve("oc2"));
        Path input = Files.createDirectory(oc2.resolve("import"));
        FileExchange exchange = new FileExchange(game);
        try {
            Files.createSymbolicLink(oc2.resolve("export"), outside);
            Files.createSymbolicLink(input.resolve("linked"), Files.write(outside.resolve("private"), new byte[0]));
        } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            Assume.assumeNoException("Symbolic links unavailable to this account", unavailable);
        }
        assertEquals(
            0,
            exchange.list()
                .size());
        assertThrows(IOException.class, () -> exchange.save("blocked", new byte[0]));
        assertFalse(Files.exists(outside.resolve("blocked")));
    }
}
