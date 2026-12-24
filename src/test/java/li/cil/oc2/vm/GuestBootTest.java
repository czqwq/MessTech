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
                event.push('unrelated')
                event.push('chat_message', 'box', 'hello')
                event.push('tail')
                local chat, box, message = event.pullMultiple(0, 'modem_message', 'chat_message')
                assert(chat == 'chat_message' and box == 'box' and message == 'hello')
                assert(event.pull(0) == 'tail')
                local keyboard = require('keyboard')
                assert(computer._serialKey('kbd', 65, keyboard.keys.a, {true}))
                local down, source, char = event.pull(1, 'key_down')
                assert(down and source == 'kbd' and char == 65 and keyboard.isShiftDown())
                assert(event.pull(1, 'key_up') and not keyboard.isKeyDown('A') and not keyboard.isShiftDown())

                -- A private robot bus can expose addon components without a built-in modem.
                local attached = {}
                local function add(address, kind, methods)
                  attached[kind] = methods or {}
                  return attached[kind]
                end
                local bus = {null = {}}
                function bus:invoke(id, name, address, method, args)
                  if name == 'getAddress' then return self.null end
                  if name == 'list' then return {card = 'sound'} end
                  assert(name == 'call' and address == 'card' and method == 'echo')
                  return args
                end
                require('oc1.bridge').discover(add, bus, 'private')
                assert(attached.sound and not attached.modem)
                local function echo(...) return attached.sound.remote.invoke('card', 'echo', ...) end
                local packet = table.pack(echo(nil, false, {[-1] = 'noise', [0] = 'sine'}, nil))
                assert(packet.n == 4 and packet[1] == nil and packet[2] == false and packet[4] == nil)
                assert(packet[3][-1] == 'noise' and packet[3][0] == 'sine')
                local recursive = {}
                recursive[1] = recursive
                assert(not pcall(echo, recursive))
                assert(not pcall(echo, {[1] = false, ['1'] = true}))
                assert(not pcall(echo, {['$ocValue'] = 'fake'}))

                -- Only the host's pre-call pause marker allows a single request to be repeated.
                local attempts, writes = 0, 0
                bus.generation = 1
                function bus:methods() return {{name = 'tryInvoke'}} end
                function bus:invoke(id, name, operation, address, method, args)
                  attempts = attempts + 1
                  if name == 'batch' then error('OC component busy', 0) end
                  assert(name == 'tryInvoke' and operation == 'call' and address == 'card' and method == 'echo')
                  if attempts == 1 then return {waitTicks = 1} end
                  writes = writes + 1
                  if args[1] == 'failed' then error('OC component busy', 0) end
                  if args[1] == 'ambiguous' then return {waitTicks = 1, result = args} end
                  return {result = args}
                end
                assert(event.push('before_pause'))
                assert(echo({waitTicks = 1}).waitTicks == 1 and attempts == 2 and writes == 1)
                assert(event.pull(1, 'before_pause'))
                assert(not pcall(echo, 'failed') and attempts == 3 and writes == 2)
                assert(not pcall(echo, 'ambiguous') and attempts == 4 and writes == 3)
                assert(not pcall(attached.sound.remote.batch, 'card', {{method = 'echo'}}) and attempts == 5)

                -- Only a filesystem's read count and capacity have an infinity convention.
                local bridge, probes = require('oc1.bridge'), 0
                bus.generation = 2
                function bus:methods()
                  return {{name = 'openPort'}, {name = 'getDeviceInfo'}, {name = 'databaseWaitTicks'}}
                end
                function bus:invoke(id, name, addr, method, args)
                  if name == 'getAddress' then return 'wired' end
                  if name == 'list' then return {disk = 'filesystem', card = 'sound'} end
                  if name == 'getDeviceInfo' then return {wired = {capacity = '42'}} end
                  if name == 'openPort' then
                    if addr == 1 then return {false} end
                    if addr == 2 then return {self.null, 'too many open ports'} end
                    error('invalid port')
                  end
                  if name == 'databaseWaitTicks' then
                    assert(addr == 'db')
                    probes = probes + 1
                    return probes == 1 and 1 or 0
                  end
                  if name == 'batch' then
                    assert(addr == 'disk' and method[1].args[2] == 2147483647)
                    return {{'bytes'}, {-1}}
                  end
                  assert(name == 'call')
                  if method == 'spaceTotal' then return {-1} end
                  return args
                end
                bridge.discover(add, bus, 'private')
                local disk, modem = attached.filesystem.remote, attached.modem
                local handle, length = disk.invoke('disk', 'read', 7, math.huge)
                assert(handle == 7 and length == 2147483647 and disk.invoke('disk', 'spaceTotal') == math.huge)
                assert(disk.invoke('card', 'spaceTotal') == -1)
                assert(not pcall(disk.invoke, 'disk', 'read', 7, -math.huge))
                assert(not pcall(disk.invoke, 'card', 'read', 7, math.huge))
                local results = disk.batch('disk', {{method='read',args={7,math.huge}}, {method='spaceTotal'}})
                assert(results[1][1] == 'bytes' and results[2][1] == math.huge)
                assert(modem.open(1) == false and not pcall(modem.open, 0))
                local opened, why = modem.open(2)
                assert(opened == nil and why == 'too many open ports')
                assert(bridge.deviceInfo(bus, 'private').wired.capacity == '42')
                bridge.waitForDatabase(bus, 'private', 'db')
                assert(probes == 2)

                local rate, transfers = 0, 0
                local transport = {}
                function transport:methods() return {{name = 'getFluidTransferRate'}, {name = 'transferFluid'}} end
                function transport:invoke(id, name, from, to, amount, tank)
                  if name == 'getFluidTransferRate' then return rate end
                  assert(name == 'transferFluid' and from == 'down' and to == 'up' and amount == 1000 and tank == 0)
                  transfers = transfers + 1
                  return amount
                end
                require('oc1.peripherals')(add,transport,{{deviceId='test',typeNames={'transposer'}}})
                local t = attached.transposer
                local ok, reason = t.transferFluid(0,1,nil,0)
                assert(ok == nil and reason == 'device has fluid transfer rate of 0' and transfers == 0)
                rate = 8000
                assert(t.getFluidTransferRate() == 8000)
                assert(event.push('before_transfer'))
                local success, amount = t.transferFluid(0,1,nil,0)
                assert(success and amount == 1000 and transfers == 1 and event.pull(1, 'before_transfer'))

                local root, path = fs.get('/')
                assert(path == '/' and root.spaceTotal() > 0 and root.type == 'filesystem')
                -- A non-primary OC disk can disappear between a rescan and the native notification.
                local drive = {address='disk', type='filesystem'}
                function drive.isDirectory(path) return path == 'sub' end
                function drive.open() return 7 end
                function drive.close() error('sent stale close') end
                function drive.read() error('sent stale read') end
                assert(fs.mount(drive, '/mnt/remote'))
                assert(fs.mount(assert(fs.proxy('/mnt/remote/sub', {bind=true,ro=true})), '/mnt/alias'))
                assert(sh.setWorkingDirectory('/mnt/alias'))
                local stale = assert(fs.open('/mnt/alias/old', 'rb'))
                function bus:invoke() error('temporary failure') end
                attached.filesystem, attached.modem = nil, nil
                bridge.discover(add, bus, 'private')
                assert(attached.filesystem.remote == disk and attached.modem and fs.get('/mnt/remote') == drive)
                assert(event.push('component_removed', 'disk', 'filesystem'))
                assert(event.pull(1, 'component_removed', 'disk', 'filesystem') and fs.get('/mnt/remote') == drive)
                function bus:invoke(id, name)
                  if name == 'list' then return {} end
                  if name == 'pullSignal' then return {'component_removed','disk','filesystem'} end
                  return self.null
                end
                bridge.discover(add, bus, 'private')
                assert(sh.getWorkingDirectory() == '/' and fs.get('/') == root)
                assert(not fs._bound('/mnt/remote') and not fs._bound('/mnt/alias'))
                assert(not stale:read(1) and not stale:close())
                assert(fs.mount(drive, '/mnt/remote'))
                bridge.pullSignal(bus, 'private')
                assert(not fs._bound('/mnt/remote'))
                function bus:invoke(id, name)
                  if name == 'list' then return {disk = 'filesystem'} end
                  return self.null
                end
                bridge.discover(add, bus, 'private')
                assert(fs.mount(drive, '/mnt/remote'))
                local removed = assert(fs.open('/mnt/remote/old', 'rb'))
                function bus:invoke() error('temporary failure') end
                bridge.discover(add, bus, 'private')
                bridge.reconcile(bus, {private = true})
                assert(fs.get('/mnt/remote') == drive)
                bridge.reconcile(bus, {})
                assert(not fs._bound('/mnt/remote') and not removed:close())
                assert(fs.mount(drive, '/mnt/remote') and fs.umount('/mnt/remote'))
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

            zip.putNextEntry(new ZipEntry("scope.lua"));
            zip.write("""
                local sh = require('shell')
                os.setenv('OC2TEST', 'parent')
                sh.setAlias('nested', '/oc1-child.lua')
                assert(coroutine.wrap(function() return os.getenv('OC2TEST') end)() == 'parent')
                local co = coroutine.create(function() return sh.getAlias('nested') end)
                assert(select(2, coroutine.resume(co)) == '/oc1-child.lua')
                sh.prime()
                local process = require('process')
                local parent = process.info().data
                assert(parent.vars == os.getenv() and parent.aliases.nested == '/oc1-child.lua')
                local task = process.load(function()
                  assert(process.info(2).data == parent and os.getenv('OC2TEST') == 'parent')
                  sh.prime()
                  os.setenv('OC2TEST', 'task')
                  sh.setAlias('nested', 'task')
                  sh.prime()
                  local data = process.info().data
                  assert(data.aliases.nested == 'task' and data.vars.OC2TEST == 'task')
                  assert(data.aliases ~= parent.aliases and data.vars ~= parent.vars)
                  return 42
                end)
                assert(process.internal.continue(task) == 42 and not process.info(task))
                assert(os.getenv('OC2TEST') == 'parent' and sh.getAlias('nested') == '/oc1-child.lua')
                -- shell.execute runs in this same OpenOS II task. Each child owns its own streams.
                do
                  local old = io.output()
                  probe = {}
                  local child = assert(io.open('/oc1-child.lua', 'w'))
                  assert(child:write([[
                    local shell = require('shell')
                    assert(arg[0] == '/oc1-child.lua' and os.getenv('OC2TEST') == 'parent')
                    assert(shell.getAlias('nested') == '/oc1-child.lua')
                    shell.prime()
                    os.setenv('OC2TEST', 'child')
                    shell.setAlias('nested', 'own')
                    shell.prime()
                    assert(require('process').info().data.aliases.nested == 'own')
                    assert(os.getenv('OC2TEST') == 'child')
                    probe.raw = assert(require('filesystem').open('/oc1-child.lua'))
                    assert(shell.setWorkingDirectory('/mnt/builtin'))
                    io.write('c')
                    assert(io.close())
                    io.output('/oc1-child.out')
                    io.write('done')
                    if ... == 'fail' then error('stop') elseif ... == 'exit' then os.exit(0) end
                  ]]) and child:close())
                  local out = io.output('/oc1-parent.out')
                  for _, arg in ipairs({'', ' fail', ' exit'}) do
                    probe.raw = nil
                    assert(sh.execute('nested' .. arg, _ENV) == (arg ~= ' fail'))
                    assert(not probe.raw:read(1) and io.output() == out and sh.getWorkingDirectory() == '/')
                    assert(os.getenv('OC2TEST') == 'parent' and sh.getAlias('nested') == '/oc1-child.lua')
                    local r = assert(io.open('/oc1-child.out'))
                    assert(r:read('*a') == 'done' and r:close())
                  end
                  io.write('p')
                  io.output(old)
                  assert(out:close())
                  local r = assert(io.open('/oc1-parent.out'))
                  assert(r:read('*a') == 'cccp' and r:close())
                end
                local h = require('sh')
                sh.setAlias('查测试', 'echo')
                assert(h.hintHandler('查测 tail', 3)[1] == '查测试 tail')
                local file = assert(io.open('/中文 目录.txt','w'))
                assert(file:close())
                assert(h.hintHandler('cat /中文 tail', 8)[1] == 'cat /中文' .. string.char(92) .. ' 目录.txt tail')
                assert(h.hintHandler('cat /mnt/buil', 14)[1] == 'cat /mnt/builtin/')
                print('SCOPE-OK')
                """.getBytes(UTF_8));
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry("after.lua"));
            zip.write("""
                assert(os.getenv('OC2TEST') == nil and not require('shell').aliases.nested)
                assert(os.getenv('PWD') == '/')
                print('PARENT-OK')
                """.getBytes(UTF_8));
            zip.closeEntry();

            zip.putNextEntry(new ZipEntry("scroll.lua"));
            zip.write("""
                local c, term = require('component'), require('term')
                local gpu = c.gpu
                term.clear()
                for i = 1, 72 do
                  gpu.setBackground(i % 2 == 0 and 0x0000ff or 0)
                  print(string.format('row %02d', i), ('x'):rep(69))
                end
                assert(gpu.get(6, 1) == '0' and gpu.get(6, 23) == '2')
                assert(select(3, gpu.get(80, 24)) == 0x0000ff)
                gpu.setBackground(0)
                term.scroll(-2)
                assert(gpu.get(1, 1) == ' ' and gpu.get(6, 3) == '0')
                assert(select(3, gpu.get(1, 3)) == 0x0000ff)
                local page = assert(gpu.allocateBuffer(81, 3))
                gpu.setActiveBuffer(page)
                gpu.set(77, 1, 'abcde')
                gpu.copy(77, 1, 4, 1, 1, 0)
                assert(gpu.get(78, 1) == 'a' and gpu.get(81, 1) == 'd')
                gpu.set(80, 1, '中')
                gpu.copy(79, 1, 3, 1, 0, 1)
                gpu.set(81, 1, 'z')
                assert(gpu.get(80, 1) == ' ' and gpu.get(80, 2) == '中')
                gpu.bitblt(0, 1, 1, 3, 1, page, 79, 2)
                gpu.freeBuffer(page)
                assert(gpu.get(2, 1) == '中')
                term.setCursor(1, 23)
                print('SCROLL-OK')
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
    public void oc1ShellPreservesParentVariablesAliasesAndStreams() throws IOException {
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, MediaImages.read("hdd/openos2"));
            await(board, "/ # ");
            board.input("oc1 /mnt/builtin/scope.lua\r".getBytes(UTF_8));
            await(board, "SCOPE-OK");
            board.input("lua /mnt/builtin/after.lua\r".getBytes(UTF_8));
            await(board, "PARENT-OK");
        }
    }

    @Test
    public void oc1TerminalScrollsInTwoMiBAndPreservesWideGlyphsAndColors() throws IOException {
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, MediaImages.read("hdd/openos2"));
            await(board, "/ # ");
            board.input("oc1 /mnt/builtin/scroll.lua\r".getBytes(UTF_8));
            await(board, "SCROLL-OK");
            await(board, "/ # ");
            assertFalse(screen(), screen().contains("not enough memory"));
        }
    }

    @Test
    public void bundledLinuxBootsFromAnUnconfiguredInstanceAndMountsBuiltinScripts() throws IOException {
        try (GuestBoard board = new GuestBoard(host(), false, Config.riscvCycleBudgetPerSecond)) {
            boot(board, MediaImages.read("hdd/sedna"), 16 << 20);
            await(board, "login:", 1800);
            board.input("root\r".getBytes(UTF_8));
            await(board, "# ");
            board.input("uname -sr && test -r /mnt/builtin/bin/oc1.lua && echo OC2-$(uname -m)\r".getBytes(UTF_8));
            await(board, "OC2-riscv64");
            assertTrue(screen(), screen().contains("Linux 6.6.32"));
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
        boot(board, disk, board.context.z80() ? 65536 : 2 * 1024 * 1024);
    }

    private static void boot(GuestBoard board, byte[] disk, int memory) throws IOException {
        boolean z80 = board.context.z80();
        board.addMemory(memory);
        board.mountBuiltins();
        board.context.firmware(MediaImages.read(z80 ? "flash/z80" : "flash/riscv"));
        ByteBufferBlockDevice drive = ByteBufferBlockDevice.wrap(ByteBuffer.wrap(disk), false);
        board.context.onClose(drive);
        StorageDevices.mountDrive(board.context, z80 ? -1 : 5, drive);
        board.boot();
    }

    private void await(GuestBoard board, String expected) throws IOException {
        await(board, expected, 200);
    }

    private void await(GuestBoard board, String expected, int limit) throws IOException {
        for (int tick = 0; tick < limit && board.running(); tick++) {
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
