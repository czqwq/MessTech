/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import java.util.BitSet;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.world.World;

import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.projector.ProjectorDevices;
import li.cil.oc2.serial.SerialDevices;
import li.cil.oc2.terminal.Terminal;

/** Server-owned, single-player machine/terminal session. A window id alone can be reused after 100 opens. */
public abstract class Session extends Container {

    public final MachineHost host;
    public final DeviceTile peripheral;
    public final Terminal terminal;

    private final EntityPlayer viewer;
    private final boolean client;
    private final int dimension;
    private final int mode;
    private final BitSet pressed = new BitSet();
    private final ScreenDecoder decoder = new ScreenDecoder();
    private long token;
    private long nextStatus;
    private long nextRefresh;
    private long nextControl;
    private long nextHistory;
    private long nextKeySync;
    private boolean historyExhausted;
    private long inputTick;
    private int inputBudget = Command.MAX_INPUT * 2;
    private boolean closed;
    private Update.Status status;

    protected Session(EntityPlayer player, MachineHost machine, boolean console) {
        this(player, machine, null, (machine.robot() ? 2 : 0) + (console ? 1 : 0));
    }

    protected Session(EntityPlayer player, DeviceTile device) {
        this(player, null, device, "terminal".equals(device.kind()) ? 4 : 5);
    }

    private Session(EntityPlayer player, MachineHost machine, DeviceTile device, int id) {
        viewer = player;
        dimension = player.dimension;
        client = player.worldObj.isRemote;
        mode = id;
        host = machine;
        peripheral = device;
        if (client) {
            terminal = new Terminal();
            terminal.setDisplayOnly(true);
        } else {
            token = ThreadLocalRandom.current()
                .nextLong() | 1L;
            terminal = host != null ? host.terminal() : mode == 4 ? SerialDevices.terminal(device) : null;
        }
    }

    public int mode() {
        return mode;
    }

    public boolean ready() {
        return !closed && token != 0;
    }

    public long transferSessionId() {
        return ready() && status != null ? token : 0L;
    }

    /** A mounted keyboard can face a remote case, but the viewer must still be allowed to use both. */
    public boolean canTransfer(EntityPlayerMP player, MachineHost target) {
        if (client || transferSessionId() == 0L
            || player != viewer
            || player.openContainer != this
            || !Packets.online(player)
            || target == null
            || player.worldObj != target.world()
            || !canInteractWith(player)
            || !target.machine()
                .isRunning())
            return false;
        if (mode == 5) return keyboardAccessible(target);
        return (mode == 1 || mode == 3) && host == target && OC2.canAccess(target.owner(), player);
    }

    protected final boolean isCurrent() {
        return viewer.openContainer == this && !closed && (client || canInteractWith(viewer));
    }

    public boolean running() {
        return client ? status != null && status.running()
            : host != null && host.machine()
                .isRunning();
    }

    public boolean starting() {
        return client ? status != null && status.starting()
            : host != null && host.machine()
                .isStarting();
    }

    public boolean powered() {
        // Lock hardware until the first authoritative server update.
        return !ready() || running() || starting();
    }

    public String error() {
        if (client) return status == null ? "" : status.error();
        if (host == null) return "";
        String key = host.busError();
        if (key == null || key.isEmpty()) key = host.machine()
            .error();
        return key == null ? "" : key;
    }

    public int energy() {
        if (client) return status == null ? 0 : status.energy();
        return host == null ? 0 : host.energy();
    }

    public int capacity() {
        if (client) return status == null ? 0 : status.capacity();
        return host == null ? 0 : host.energyCapacity();
    }

    public int consumption() {
        if (client) return status == null ? 0 : status.consumption();
        return host == null ? 0 : host.energyPerTick();
    }

    public int address() {
        if (client) return status == null ? 0 : status.address();
        return mode == 4 ? SerialDevices.address(peripheral) : 0;
    }

    public int baudRate() {
        if (client) return status == null ? 9600 : status.baudRate();
        return mode == 4 ? SerialDevices.baudRate(peripheral) : 9600;
    }

    public boolean connected() {
        if (client) return status != null && status.connected();
        return mode == 4 ? SerialDevices.connected(peripheral)
            : mode == 5 && keyboardAccessible(peripheral.controller());
    }

    private boolean keyboardAccessible(MachineHost controller) {
        World world = viewer.worldObj;
        if (world == null || !ProjectorDevices.keyboardOf(peripheral, controller)
            || controller.world() != world
            || !OC2.canAccess(controller.owner(), viewer)) return false;
        if (controller instanceof Entity robot) {
            return !robot.isDead && world.getEntityByID(robot.getEntityId()) == robot;
        }
        return controller instanceof DeviceTile computer && loaded(world, computer);
    }

    private static boolean loaded(World world, DeviceTile tile) {
        return !tile.isInvalid() && tile.getWorldObj() == world
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        if (closed || player != viewer
            || player.worldObj == null
            || !player.isEntityAlive()
            || player.dimension != dimension) return false;
        if (host instanceof Entity robot) {
            World world = player.worldObj;
            return robot.worldObj == world && !robot.isDead
                && player.getDistanceSqToEntity(robot) <= 64
                && world.getEntityByID(robot.getEntityId()) == robot
                && host.canUse(player)
                && (client || !displaysText() || terminal == host.terminal());
        }
        if (host instanceof DeviceTile computer) return nearby(player, computer) && host.canUse(player)
            && (client || !displaysText() || terminal == host.terminal());
        return nearby(player, peripheral) && (mode == 4 ? "terminal" : "keyboard").equals(peripheral.kind())
            && peripheral.canUse(player)
            && (client || (mode == 4 ? terminal == SerialDevices.terminal(peripheral) : !peripheral.keyboardBlocked()));
    }

    static boolean nearby(EntityPlayer player, DeviceTile tile) {
        World world = player.worldObj;
        return world != null && tile != null
            && player.getDistanceSq(tile.xCoord + 0.5, tile.yCoord + 0.5, tile.zCoord + 0.5) <= 64
            && loaded(world, tile);
    }

    @Override
    public void detectAndSendChanges() {
        if (client) {
            super.detectAndSendChanges();
            return;
        }
        if (!(viewer instanceof EntityPlayerMP player) || !isCurrent()) return;
        super.detectAndSendChanges();
        Update.Status current = new Update.Status(
            mode,
            running(),
            starting(),
            connected(),
            energy(),
            capacity(),
            consumption(),
            address(),
            baudRate(),
            error());
        if (mode == 5 && !current.connected() && !pressed.isEmpty()) releaseKeys();
        if (current.equals(status) && Packets.tick() < nextStatus) return;
        boolean first = status == null;
        status = current;
        nextStatus = Packets.tick() + 40;
        Update message = new Update(Update.STATUS, dimension, windowId, token);
        message.status = current;
        Packets.send(player, message);
        if (first && (displaysText() || mode == 5)) Displays.open(player, this, token);
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        if (closed || player != viewer) return;
        closed = true;
        if (!client && player instanceof EntityPlayerMP serverPlayer) {
            releaseKeys();
            Displays.close(serverPlayer, this);
        }
        // Vanilla drops the cursor stack. Never touch an item carried in a later or unrelated window.
        if (player.openContainer == this) super.onContainerClosed(player);
    }

    void releaseKeys() {
        if (client || mode != 5) return;
        for (int code = pressed.nextSetBit(0); code >= 0; code = pressed.nextSetBit(code + 1)) {
            ProjectorDevices.key(peripheral, viewer, code, false);
        }
        pressed.clear();
    }

    private boolean displaysText() {
        return mode == 1 || mode == 3 || mode == 4;
    }

    private boolean maySend() {
        return client && ready() && viewer.openContainer == this;
    }

    private Command command(int operation) {
        return new Command(operation, dimension, windowId, token);
    }

    public void input(byte[] bytes) {
        if (!maySend() || !displaysText() || bytes == null || bytes.length == 0 || bytes.length > Command.MAX_INPUT) {
            return;
        }
        Command message = command(Command.INPUT);
        message.bytes = bytes;
        Packets.send(message);
    }

    public void power(Packets.Action action) {
        if (!maySend() || host == null) return;
        Command message = command(Command.POWER);
        message.a = action.ordinal();
        Packets.send(message);
    }

    public void toggleGui() {
        if (maySend() && host != null) Packets.send(command(Command.SWITCH));
    }

    public void key(int linuxKeyCode, boolean down) {
        if (!maySend() || mode != 5
            || linuxKeyCode < 1
            || linuxKeyCode > Command.MAX_KEY
            || !ProjectorDevices.supportsKey(linuxKeyCode)
            || pressed.get(linuxKeyCode) == down
            || (down && (!connected() || pressed.cardinality() >= Command.MAX_PRESSED))) return;
        pressed.set(linuxKeyCode, down);
        Command message = command(Command.KEY);
        message.a = linuxKeyCode;
        message.b = down ? 1 : 0;
        Packets.send(message);
    }

    /** Drop GUI keyboard focus, including when a file picker opens over the keyboard. */
    public void releaseInputKeys() {
        if (!client || mode != 5) return;
        for (int code = pressed.nextSetBit(0); code >= 0; code = pressed.nextSetBit(code + 1)) {
            key(code, false);
        }
        pressed.clear();
    }

    public void configure(int address, int baudRate) {
        if (!maySend() || mode != 4) return;
        Command message = command(Command.CONFIGURE);
        message.a = address;
        message.b = baudRate;
        Packets.send(message);
    }

    void receive(Update message) {
        if (!client || closed || windowId != message.window || dimension != message.dimension) return;
        if (ready() && message.token != token) return;
        if (message.kind == Update.STATUS) {
            if (message.status.mode() != mode) return;
            token = message.token;
            status = message.status;
            if (mode == 5 && !status.connected()) pressed.clear();
        } else if (ready() && displaysText()) {
            if (message.kind == Update.HISTORY) {
                if (message.bytes.length == 0) historyExhausted = true;
                else terminal.prependHistory(message.bytes);
                nextHistory = 0;
            } else {
                decoder.accept(terminal, message);
                if (message.kind == Update.SNAPSHOT) historyExhausted = false;
            }
        }
    }

    void poll(long now) {
        if (!maySend()) return;
        // Recover a dropped release even while focus stays on a quiet keyboard for a long time.
        if (mode == 5 && connected() && now >= nextKeySync) {
            Command state = command(Command.KEY_STATE);
            state.keys = (BitSet) pressed.clone();
            Packets.send(state);
            nextKeySync = now + 20;
        }
        if (!displaysText()) return;
        if (decoder.synchronizedScreen()) {
            nextRefresh = 0;
            // Pull older history only when the user has scrolled close to the top of the local buffer.
            if (now >= nextHistory && !historyExhausted
                && terminal.getScrollOffset() > 0
                && terminal.getScrollbackSize() < Config.terminalScrollbackLines
                && terminal.getScrollOffset() + 8 >= terminal.getScrollbackSize()
                && terminal.oldestLine() > 0) {
                Command request = command(Command.HISTORY);
                request.oldestLine = terminal.oldestLine();
                Packets.send(request);
                nextHistory = now + 10;
            }
            return;
        }
        if (nextRefresh == 0) {
            nextRefresh = now + 10;
        } else if (now >= nextRefresh) {
            nextRefresh = now + 20;
            Packets.send(command(Command.RESYNC));
        }
    }

    void handle(EntityPlayerMP player, Command message) {
        if (client || player.openContainer != this
            || message.dimension != dimension
            || message.token != token
            || message.window != windowId
            || !canInteractWith(player)) return;
        long now = Packets.tick();
        switch (message.operation) {
            case Command.INPUT -> {
                if (!displaysText()) return;
                inputBudget = (int) Math.min(2L * Command.MAX_INPUT, inputBudget + (now - inputTick) * 512L);
                inputTick = now;
                if (message.bytes.length > inputBudget) return;
                inputBudget -= message.bytes.length;
                if (mode == 4) SerialDevices.input(peripheral, message.bytes);
                else if (running()) host.machine()
                    .input(message.bytes);
            }
            case Command.POWER -> {
                if (host == null || now < nextControl) return;
                nextControl = now + 4;
                switch (Packets.Action.values()[message.a]) {
                    case START -> {
                        if (!powered()) host.machine()
                            .start();
                    }
                    case SHUTDOWN -> {
                        if (powered()) host.machine()
                            .shutdown();
                    }
                    case REBOOT -> {
                        if (powered()) host.machine()
                            .reboot();
                    }
                    case STOP -> host.machine()
                        .stop();
                }
                host.changed();
            }
            case Command.SWITCH -> {
                if (host != null && player.inventory.getItemStack() == null) OC2.open(host, player, !displaysText());
            }
            case Command.KEY -> {
                boolean down = message.b != 0;
                if (mode != 5 || !ProjectorDevices.supportsKey(message.a) || pressed.get(message.a) == down) return;
                if (down && (!connected() || pressed.cardinality() >= Command.MAX_PRESSED)) return;
                pressed.set(message.a, down);
                ProjectorDevices.key(peripheral, player, message.a, down);
            }
            case Command.KEY_STATE -> {
                if (mode != 5 || now < nextKeySync) return;
                nextKeySync = now + 4;
                if (!connected()) {
                    releaseKeys();
                    return;
                }
                for (int code = message.keys.nextSetBit(0); code >= 0; code = message.keys.nextSetBit(code + 1)) {
                    if (!ProjectorDevices.supportsKey(code)) return;
                }
                synchronizeKeys(
                    pressed,
                    message.keys,
                    (code, down) -> ProjectorDevices.key(peripheral, player, code, down));
            }
            case Command.CONFIGURE -> {
                if (mode != 4 || now < nextControl) return;
                nextControl = now + 2;
                SerialDevices.configure(peripheral, message.a, message.b);
            }
            case Command.RESYNC -> {
                if (displaysText() && now >= nextRefresh) {
                    nextRefresh = now + 20;
                    Displays.resync(player, this);
                }
            }
            case Command.HISTORY -> {
                if (displaysText() && now >= nextHistory) {
                    nextHistory = now + 4;
                    Displays.history(player, this, message.oldestLine);
                }
            }
            default -> {}
        }
    }

    @FunctionalInterface
    interface KeyEvent {

        void send(int code, boolean down);
    }

    /**
     * Release obsolete keys before replaying the held set. A remounted keyboard starts empty and deduplicates per
     * player.
     */
    static void synchronizeKeys(BitSet actual, BitSet target, KeyEvent handler) {
        for (int code = actual.nextSetBit(0); code >= 0; code = actual.nextSetBit(code + 1)) {
            if (!target.get(code)) handler.send(code, false);
        }
        for (int code = target.nextSetBit(0); code >= 0; code = target.nextSetBit(code + 1)) {
            handler.send(code, true);
        }
        actual.clear();
        actual.or(target);
    }
}
