/* SPDX-License-Identifier: MIT */

package li.cil.oc2.vm;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.fs.BuiltinFileSystem;
import li.cil.oc2.media.MediaImages;
import li.cil.oc2.rpc.SystemDevice;
import li.cil.oc2.storage.StorageDevices;
import li.cil.oc2.terminal.Terminal;
import li.cil.sedna.device.block.ByteBufferBlockDevice;

/**
 * Runs the shipped firmware and operating systems with the production CPU, disk, 9P, RPC, UART and terminal.
 * The host supplies only the identity and power of a standalone computer. No Minecraft world or game registry.
 */
public class GuestBootTest {

    @ClassRule
    public static final TemporaryFolder CONFIG = new TemporaryFolder();

    private static final UUID ADDRESS = UUID.fromString("f837be7a-c24c-456a-8c76-5887b146bc42");
    private final Terminal terminal = new Terminal();
    private long gameTime;

    @BeforeClass
    public static void loadMediaAndGuestPrograms() throws IOException {
        MediaImages.initialize(CONFIG.getRoot());
        Path packs = CONFIG.getRoot()
            .toPath()
            .resolve("oc2/data/test/file_systems");
        Files.createDirectories(packs);
        Files.write(packs.resolve("guest.json"), "{\"order\":1}".getBytes(UTF_8));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(packs.resolve("guest.zip")))) {
            // Unmodified OpenComputers loot/openos/bin/address.lua (MIT, META-INF/oc2/LICENSE-OpenComputers).
            zip.putNextEntry(new ZipEntry("address.lua"));
            zip.write("""
                local computer = require("computer")
                io.write(computer.address(),"\\n")
                """.getBytes(UTF_8));
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry("check.lua"));
            zip.write("""
                local component = require('component')
                local computer = require('computer')
                local event = require('event')
                local fs, sh = require('filesystem'), require('shell')
                local gpu = assert(component.getPrimary('gpu'))
                assert(component.proxy(gpu.address).type == 'gpu')
                local width, height = gpu.getResolution()
                assert(width == 80 and height == 24)
                assert(require('sides').front == 3 and require('colors').red == 14)
                assert(require('bit32').bnot(0) == 4294967295)
                assert(computer.energy() == 1357)
                local count = 0
                event.timer(0.01, function()
                  count = count + 1
                  if count == 2 then event.push('signal', nil, count) end
                end, 2)
                local name, empty, value = event.pull(2, 'signal')
                assert(name == 'signal' and empty == nil and value == 2)
                local root, path = fs.get('/')
                assert(path == '/' and root.spaceTotal() > 0 and root.type == 'filesystem')
                local p = sh.resolve('/oc1-check.tmp')
                local f = assert(io.open(p,'wb'))
                assert(f:write('disk-persisted\\0test\\n'))
                assert(f:close())
                f = assert(io.open(p,'rb'))
                assert(f:read('*a') == 'disk-persisted\\0test\\n')
                assert(f:close())
                print('OC1-OK')
                """.getBytes(UTF_8));
            zip.closeEntry();

            // OpenOS II's own Lua runner must still load native libraries after an OC1 program exits.
            zip.putNextEntry(new ZipEntry("direct.lua"));
            zip.write("""
                local component = require('component')
                local devices = require('devices')
                local codec = require('serialization')
                local address = component.list('computer')()
                assert(address and address == devices:find('system'):invoke('address'))
                assert(codec.unserialize(codec.serialize({address}))[1] == address)
                print('DIRECT-OK')
                """.getBytes(UTF_8));
            zip.closeEntry();
        }
        BuiltinFileSystem.initialize(CONFIG.getRoot());
    }

    @AfterClass
    public static void removeGuestPrograms() throws IOException {
        BuiltinFileSystem.initialize(CONFIG.newFolder("clean"));
    }

    @Test
    public void openOsRestoresAnUnfinishedCommandAndExecutesOriginalOpenComputersLua() throws IOException {
        byte[] disk = MediaImages.read("hdd/openos2");
        ByteArrayOutputStream snapshot = new ByteArrayOutputStream();
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, disk);
            await(board, "/ # ");
            assertTrue(screen(), screen().contains("on OpenOS II"));
            // The suffix alone is not a valid command. A silent cold boot cannot pass the next assertion.
            board.input("oc1 /mnt/buil".getBytes(UTF_8));
            await(board, "oc1 /mnt/buil");
            board.context.save();
            board.write(new DataOutputStream(snapshot));
        }
        try (GuestBoard resumed = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(resumed, disk);
            resumed.read(new DataInputStream(new ByteArrayInputStream(snapshot.toByteArray())));
            resumed.input("tin/address.lua\r".getBytes(UTF_8));
            await(resumed, ADDRESS.toString());
            resumed.input("lua /mnt/builtin/direct.lua\r".getBytes(UTF_8));
            await(resumed, "DIRECT-OK");
        }
    }

    @Test
    public void openComputersModulesWriteReadableMediaAcrossPowerCycles() throws IOException {
        byte[] disk = MediaImages.read("hdd/openos2");
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, disk);
            await(board, "/ # ");
            board.input("oc1 /mnt/builtin/check.lua\r".getBytes(UTF_8));
            await(board, "OC1-OK");
            board.input("shutdown\r".getBytes(UTF_8));
            for (int tick = 0; tick < 200 && board.running(); tick++) tick(board);
            assertFalse(screen(), board.running());
        }
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, disk);
            terminal.reset();
            await(board, "/ # ");
            board.input("cat /oc1-check.tmp\r".getBytes(UTF_8));
            await(board, "disk-persisted");
        }
    }

    @Test
    public void cpmBootsFromFloppyAndEnumeratesTheMidLevelBus() throws IOException {
        try (GuestBoard board = new GuestBoard(host(), true, Config.z80CycleBudgetPerSecond)) {
            boot(board, MediaImages.read("floppy/cpm"));
            await(board, "A>");
            board.input("DEVS\r".getBytes(UTF_8));
            await(board, "SYSTEM");
        }
    }

    private MachineHost host() {
        return (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (instance, method, args) -> switch (method.getName()) {
            case "machineId" -> ADDRESS;
            case "robot" -> false;
            case "terminal" -> terminal;
            case "energy" -> 1357;
            case "energyCapacity" -> 2000;
            case "consumeEnergy" -> true;
            case "rpcDevices" -> Collections.singletonList(SystemDevice.create((MachineHost) instance));
            default -> throw new AssertionError("Unexpected world access: " + method);
            });
    }

    private static void boot(GuestBoard board, byte[] disk) throws IOException {
        boolean z80 = board.context.z80();
        board.addMemory(z80 ? 65536 : 2 * 1024 * 1024);
        board.mountBuiltins();
        board.context.firmware(MediaImages.read(z80 ? "flash/z80" : "flash/riscv"));
        ByteBufferBlockDevice drive = ByteBufferBlockDevice.wrap(ByteBuffer.wrap(disk), false);
        board.context.onClose(drive);
        StorageDevices.mountDrive(board.context, z80 ? -1 : 5, drive);
        board.boot();
    }

    private void await(GuestBoard board, String expected) throws IOException {
        for (int tick = 0; tick < 200 && board.running(); tick++) {
            tick(board);
            if (screen().contains(expected)) return;
        }
        fail("Missing " + expected + " after " + board.instructions() + " instructions:\n" + screen());
    }

    private void tick(GuestBoard board) throws IOException {
        board.tick(gameTime++, false);
        for (int cycles = 0; cycles < board.frequency / 20 && board.running() && !board.outputFull(); cycles += 1000) {
            board.step(1000);
        }
        terminal.put(board.drain());
        byte[] answers = terminal.drainInput();
        if (answers.length != 0) board.input(answers);
    }

    private String screen() {
        StringBuilder text = new StringBuilder();
        for (int y = 0; y < Terminal.HEIGHT; y++) {
            for (int x = 0; x < Terminal.WIDTH; x++) {
                text.append((char) Terminal.getCharacter(terminal.getDisplayCell(y, x)));
            }
            text.append('\n');
        }
        return text.toString();
    }
}
