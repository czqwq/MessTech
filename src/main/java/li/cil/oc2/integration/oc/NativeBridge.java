/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;

import com.mojang.authlib.GameProfile;

import li.cil.oc.Settings;
import li.cil.oc.api.API;
import li.cil.oc.api.Network;
import li.cil.oc.api.driver.DeviceInfo;
import li.cil.oc.api.internal.Database;
import li.cil.oc.api.machine.Arguments;
import li.cil.oc.api.machine.Callback;
import li.cil.oc.api.machine.Context;
import li.cil.oc.api.machine.Machine;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.ComponentConnector;
import li.cil.oc.api.network.Environment;
import li.cil.oc.api.network.Message;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.Packet;
import li.cil.oc.api.network.Visibility;
import li.cil.oc.server.component.NetworkCard;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.integration.drivers.NativeDrivers;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.vm.VirtualMachine;

/**
 * OC's node host. Must be public so that OC's generated callback classes can invoke the annotated methods.
 * Constructed only on the server when OpenComputers is installed.
 */
public final class NativeBridge implements OCEnvironment.Connection, Environment, DeviceInfo, Context {

    private static final int MAX_CALLS = 64;

    final MachineHost host;
    final ComponentConnector node;
    final NativeDrivers drivers;
    private final NativeDatabases databases;
    private final OCEnvironment tile;
    private final Thread serverThread = Thread.currentThread();
    private final GuestDevice guest;
    private final RpcDevice device;
    private final ArrayDeque<Object[]> signals = new ArrayDeque<>();

    private boolean removed;
    private boolean running;
    private boolean networkChanged = true;
    private long pauseUntil;
    private long callTick = Long.MIN_VALUE;
    private int calls;
    private double budget;
    private boolean inCall;
    private boolean direct;
    private boolean synchronousCall;

    static NativeBridge create(OCEnvironment tile) {
        if (API.network == null) return null;
        NativeBridge bridge = new NativeBridge((MachineHost) tile, tile);
        return bridge.node != null ? bridge : null;
    }

    static NativeBridge createRobot(MachineHost host) {
        if (API.network == null || !host.robot()) return null;
        NativeBridge bridge = new NativeBridge(host, null);
        return bridge.node != null ? bridge : null;
    }

    private NativeBridge(MachineHost host, OCEnvironment tile) {
        this.tile = tile;
        this.host = host;
        node = Network.newNode(this, Visibility.Network)
            .withComponent("oc2_computer", tile == null ? Visibility.None : Visibility.Network)
            .withConnector()
            .create();
        drivers = node == null ? null : new NativeDrivers(host, node);
        databases = node == null ? null : new NativeDatabases(host, node);
        guest = new GuestDevice(this);
        device = new RpcDevice(host.machineId() + ":opencomputers", "opencomputers", guest);
    }

    @Override
    public ComponentConnector node() {
        return node;
    }

    @Override
    public RpcDevice device() {
        return device;
    }

    boolean wired() {
        return tile != null;
    }

    private Component database(String address) {
        if (!isRunning() || inCall) return null;
        try {
            Component target = guest.get(address);
            return "database".equals(target.name()) && target.host() instanceof Database ? target : null;
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            return null;
        }
    }

    int databaseWaitTicks(String address) {
        // A preflight for a local OC2 device, never a lease on the database or a call-budget reservation.
        if (!connected()) return 0;
        int ticks = remainingPause();
        return ticks > 0 && database(address) != null ? ticks : 0;
    }

    @Override
    public Object visibleDatabase(String address) {
        Component target = database(address);
        if (target == null) return null;
        Paused.check(remainingPause());
        drivers.check(target);
        if (!guest.visible(target)) return null;
        reserveCall();
        return target.host();
    }

    @Override
    public void sync() {
        drivers.sync();
        databases.sync();
        networkChanged = true;
    }

    @Override
    public void saveCards() {
        drivers.saveCards();
        databases.save();
    }

    int slot(String address) {
        int slot = databases.slot(address);
        return slot >= 0 ? slot : drivers.slot(address);
    }

    @Override
    public Map<String, String> getDeviceInfo() {
        Map<String, String> info = new LinkedHashMap<>();
        info.put(DeviceAttribute.Class, DeviceClass.System);
        info.put(DeviceAttribute.Vendor, "OpenComputers II");
        info.put(DeviceAttribute.Product, "OC2");
        info.put(DeviceAttribute.Description, "OpenComputers II computer");
        return info;
    }

    @Override
    public void tick() {
        if (removed) return;
        if (node.network() == null) {
            if (wired()) Network.joinOrCreateNetwork(tile);
            else Network.joinNewNetwork(node);
            if (node.network() == null) return;
            host.changed();
        }
        drivers.tick();
        databases.sync();
        if (wired()) charge();
        guest.resetFrameBudget();
        if (!isRunning()) {
            if (running) shutdown();
        } else if (!running) {
            running = true;
            node.sendToReachable("computer.started");
            networkChanged = true;
        }
        // Some OC components can change visibility without physically disconnecting.
        // The bus scans after this tick. Diffing a restored network sooner would report every adapter as removed.
        if (running && host.state()
            .busReady()
            && (networkChanged || host.world()
                .getTotalWorldTime() % 20L == 0)) {
            networkChanged = false;
            guest.refresh();
        }
    }

    private void charge() {
        if (!Config.useEnergy || Settings.get()
            .ignorePower()) return;
        int space = host.energyCapacity() - host.energy();
        if (space <= 0) return;
        double ratio = Settings.get()
            .ratioRedstoneFlux();
        if (!(ratio > 0) || !Double.isFinite(ratio)) return;
        int request = Math.min(space, (int) (node.globalBuffer() / ratio));
        if (request <= 0) return;
        int amount = Math.min(request, host.receiveEnergy(request, true));
        if (amount > 0 && node.tryChangeBuffer(-amount * ratio)) {
            int accepted = host.receiveEnergy(amount, false);
            if (accepted < amount) node.changeBuffer((amount - accepted) * ratio);
        }
    }

    @Override
    public void remove() {
        if (removed) return;
        removed = true;
        reset();
        try {
            drivers.remove();
        } finally {
            try {
                databases.remove();
            } finally {
                node.remove();
            }
        }
    }

    @Override
    public void shutdown() {
        boolean notify = running && connected();
        running = false;
        reset();
        if (notify) node.sendToReachable("computer.stopped");
    }

    private void reset() {
        signals.clear();
        guest.reset();
        pauseUntil = 0;
    }

    @Override
    public NBTTagCompound save() {
        NBTTagCompound tag = new NBTTagCompound();
        node.save(tag);
        guest.save(tag);
        if (running) {
            tag.setBoolean("running", true);
            GuestSnapshot.saveSignals(tag, signals);
            guest.saveKnown(tag);
            if (connected()) {
                int pause = remainingPause();
                if (pause > 0) tag.setInteger("pause", pause);
            }
        }
        drivers.save(tag);
        databases.save();
        return tag;
    }

    @Override
    public void restore(NBTTagCompound tag) {
        // This is a fixed-visibility zero-buffer connector. Only its network-assigned identity is persistent.
        String address = tag.getString("address");
        if (!address.isEmpty() && address.length() <= 128) {
            NBTTagCompound id = new NBTTagCompound();
            id.setString("address", address);
            node.load(id);
        }
        boolean powered = host.machine()
            .isStarting()
            || host.machine()
                .isRunning();
        guest.restore(tag, powered);
        // Re-announcing computer.started when resuming closes the guest's existing OC filesystem descriptors.
        running = powered && tag.getBoolean("running");
        if (running) {
            GuestSnapshot.restoreSignals(tag, signals);
            guest.restoreKnown(tag);
            int pause = tag.getInteger("pause");
            if (pause > 0) pauseUntil = host.world()
                .getTotalWorldTime() + pause;
        }
        drivers.restore(tag);
    }

    @Override
    public void onConnect(Node other) {
        networkChanged = true;
    }

    @Override
    public void onDisconnect(Node other) {
        if (other == node) reset();
        else if (other instanceof Component component) guest.disconnected(component);
        networkChanged = true;
    }

    boolean connected() {
        return Thread.currentThread() == serverThread && !removed
            && (tile == null || !tile.isInvalid())
            && node.network() != null;
    }

    @Override
    public boolean sendFrame(byte[] frame) {
        return wired() && isRunning() && guest.sendFrame(frame);
    }

    @Override
    public void onMessage(Message message) {
        if (!connected()) return;
        Node source = message.source();
        if (source == null || source == node || source.network() != node.network()) return;
        Object[] data = message.data();
        if (data == null) return;
        if ("network.message".equals(message.name())) {
            // Modems are deliberately reachable over the network even when their callbacks are neighbour-only.
            if (wired() && data.length == 1 && data[0] instanceof Packet packet) guest.receive(source, packet);
            return;
        }
        // CompoundBlockEnvironment deliberately hides its child callbacks but their events (e.g. AE2 updates)
        // still reach native computers. Use message reachability here, component visibility only for callbacks.
        if (!isRunning() || !Config.allowOCComponents || !node.canBeReachedFrom(source)) return;
        if (!drivers.valid(source) || source instanceof Component component && !GuestCalls.allowed(component)) return;
        int start;
        if ("computer.signal".equals(message.name())) start = 0;
        else if ("computer.checked_signal".equals(message.name()) && data.length >= 2
            && data[0] instanceof EntityPlayer player
            && player.worldObj == host.world()
            && OC2.canAccess(host.owner(), player)) start = 1;
        else return;
        if (data.length <= start || data.length > OCValues.MAX_ARGS || !(data[start] instanceof String name)) return;
        // A native card rebroadcasts its own received packets to the network. A different computer's
        // private modem must not bypass the ports and address checks of our wired modem.
        if ("modem_message".equals(name) && (!(source instanceof Component modem) || !guest.visible(modem))) return;
        Object[] args = new Object[data.length - start];
        args[0] = source.address();
        System.arraycopy(data, start + 1, args, 1, args.length - 1);
        signal(name, args);
    }

    @Override
    public boolean signal(String name, Object... args) {
        if (!isRunning() || signals.size() >= GuestSnapshot.MAX_SIGNALS
            || name == null
            || name.isEmpty()
            || name.length() > 128
            || args == null
            || args.length > OCValues.MAX_ARGS) return false;
        Object[] event = new Object[args.length + 1];
        event[0] = name;
        try {
            Object[] copied = OCValues.signal(args);
            System.arraycopy(copied, 0, event, 1, copied.length);
        } catch (IllegalArgumentException ignored) {
            return false;
        }
        signals.addLast(event);
        guest.wake(signals.size());
        // The RPC event channel is JSON-only. Keep binary payloads and null slots in the polled queue.
        device.sendEvent("signal", Collections.singletonMap("name", name));
        return true;
    }

    Object[] pullSignal() {
        return signals.isEmpty() ? new Object[0] : signals.removeFirst();
    }

    boolean message(String address, Object[] data) {
        if (data.length >= OCValues.MAX_ARGS) return false;
        Object[] args = new Object[data.length + 1];
        args[0] = address;
        System.arraycopy(data, 0, args, 1, data.length);
        return signal("oc2_message", args);
    }

    private boolean reachable(Context context) {
        if (!wired() || !connected() || context == null) return false;
        Node source = context.node();
        return source != null && source != node && source.network() == node.network() && node.canBeSeenFrom(source);
    }

    private boolean authorized(Context context) {
        if (!Config.allowOCControl || !reachable(context)) return false;
        return owns(context);
    }

    private boolean owns(Context context) {
        UUID owner = host.owner();
        if (owner == null || !Config.ownerOnly) return true;
        if (context instanceof NativeBridge bridge) return owner.equals(bridge.host.owner());
        if (!(context instanceof Machine machine)) return false;
        // OC machines with an empty users list are public. They must not be able to switch an owned case off.
        String ownerName = nameOf(owner);
        if (ownerName == null) return false;
        for (String user : machine.users()) {
            if (ownerName.equalsIgnoreCase(user)) return machine.canInteract(ownerName);
        }
        return false;
    }

    /** A switched packet's source address is data, never proof that the sender controls this case. */
    boolean mayWake(Node source, Packet packet) {
        if (!wired() || !Config.allowOCControl || !connected()) return false;
        if (!Config.ownerOnly || host.owner() == null) return true;
        if (!packet.source()
            .equals(source.address())) return false;
        if (source.host() instanceof NativeBridge peer) return peer.node == source && owns(peer);
        if (!(source.host() instanceof NetworkCard card) || card.node() != source
            || !(card.host() instanceof li.cil.oc.api.machine.MachineHost sender)) return false;
        // A wired card can be shared. Only a card with a single identifiable computer is unambiguous.
        Machine machine = sender.machine();
        if (machine == null || machine.node() == null || !source.isNeighborOf(machine.node())) return false;
        for (Node neighbor : source.neighbors()) {
            if (!(neighbor.host() instanceof Context caller)) continue;
            if (caller != machine || caller.node() != neighbor) return false;
        }
        return machine.node()
            .host() == machine && owns(machine);
    }

    boolean canAccess(Machine machine) {
        if (machine.users().length == 0) return true;
        UUID owner = host.owner();
        if (owner == null) return false;
        String name = nameOf(owner);
        return name != null && machine.canInteract(name);
    }

    private String nameOf(UUID owner) {
        EntityPlayer player = host.world()
            .func_152378_a(owner);
        if (player != null) return player.getGameProfile()
            .getName();
        // Never start a profile lookup on the network from a computer callback.
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.func_152358_ax() == null) return null;
        GameProfile profile = server.func_152358_ax()
            .func_152652_a(owner);
        return profile == null ? null : profile.getName();
    }

    @Callback(doc = "function():boolean -- Start the OC2 computer.")
    public Object[] start(Context context, Arguments args) {
        return authorized(context) ? result(start()) : denied();
    }

    @Callback(doc = "function():boolean -- Request a guest shutdown.")
    public Object[] shutdown(Context context, Arguments args) {
        if (!authorized(context)) return denied();
        if (!isRunning()) return result(false);
        host.machine()
            .shutdown();
        return result(true);
    }

    @Callback(doc = "function():boolean -- Power off the OC2 computer immediately.")
    public Object[] stop(Context context, Arguments args) {
        return authorized(context) ? result(stop()) : denied();
    }

    @Callback(doc = "function():boolean -- Reboot the OC2 computer.")
    public Object[] reboot(Context context, Arguments args) {
        if (!authorized(context)) return denied();
        if (!isRunning()) return result(false);
        host.machine()
            .reboot();
        return result(true);
    }

    @Callback(doc = "function():boolean -- Check whether the OC2 computer is powered on.")
    public Object[] isRunning(Context context, Arguments args) {
        return reachable(context) ? result(isRunning()) : denied();
    }

    @Callback(doc = "function():number -- Current energy in RF.")
    public Object[] getEnergy(Context context, Arguments args) {
        return reachable(context) ? result(host.energy()) : denied();
    }

    @Callback(doc = "function():number -- Maximum energy in RF.")
    public Object[] getMaxEnergy(Context context, Arguments args) {
        return reachable(context) ? result(host.energyCapacity()) : denied();
    }

    @Callback(doc = "function():string -- Last boot error translation key, or nil.")
    public Object[] lastError(Context context, Arguments args) {
        if (!reachable(context)) return denied();
        String key = host.machine()
            .error();
        return result(key == null || key.isEmpty() ? null : key);
    }

    @Callback(doc = "function(data...):boolean -- Queue an oc2_message signal on the OC2 computer.")
    public Object[] send(Context context, Arguments args) {
        if (!reachable(context)) return denied();
        if (args.count() >= OCValues.MAX_ARGS) return result(false);
        Object[] data = new Object[args.count()];
        for (int i = 0; i < data.length; i++) data[i] = args.checkAny(i);
        return result(
            message(
                context.node()
                    .address(),
                data));
    }

    private static Object[] result(Object value) {
        return new Object[] { value };
    }

    private static Object[] denied() {
        return new Object[] { null, "access denied" };
    }

    // OC Context for calls made by the guest. The caller never gets an OC Machine or a synthetic player.
    @Override
    public boolean canInteract(String player) {
        if (!connected() || player == null) return false;
        EntityPlayer online = host.world()
            .getPlayerEntityByName(player);
        return OC2.canAccess(host.owner(), online);
    }

    @Override
    public boolean isRunning() {
        if (!connected()) return false;
        VirtualMachine vm = host.machine();
        return vm.isRunning() || vm.isStarting();
    }

    @Override
    public boolean start() {
        if (!wired() || !Config.allowOCControl || !connected() || inCall || isRunning()) return false;
        host.machine()
            .start();
        return isRunning();
    }

    @Override
    public boolean stop() {
        if (!wired() || !Config.allowOCControl || inCall || !isRunning()) return false;
        host.machine()
            .stop();
        return true;
    }

    @Override
    public boolean isPaused() {
        return connected() && remainingPause() > 0;
    }

    private int remainingPause() {
        long ticks = pauseUntil - host.world()
            .getTotalWorldTime();
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, ticks));
    }

    @Override
    public boolean pause(double seconds) {
        if (!isRunning() || !Double.isFinite(seconds) || seconds < 0) return false;
        long deadline = host.world()
            .getTotalWorldTime() + Math.max(1, (int) Math.ceil(seconds * 20));
        if (deadline <= pauseUntil) return false;
        pauseUntil = deadline;
        return true;
    }

    @Override
    public void consumeCallBudget(double cost) {
        if (!inCall || !direct) return;
        if (cost < 0 || !Double.isFinite(cost)) {
            throw new IllegalStateException("OC call budget exhausted");
        }
        if (cost > budget + 1e-9) {
            // OC would retry on the server thread. We already run there. Move this call to the
            // one synchronous slot without repeating any side effects (e.g. advancing a file handle).
            if (synchronousCall) throw new IllegalStateException("OC call budget exhausted");
            synchronousCall = true;
            direct = false;
            budget = 0;
            return;
        }
        budget -= cost;
    }

    private void reserveCall() {
        long tick = host.world()
            .getTotalWorldTime();
        if (callTick != tick) {
            callTick = tick;
            budget = 1;
            calls = 0;
            synchronousCall = false;
        }
        if (++calls > MAX_CALLS) throw new IllegalStateException("OC call budget exhausted");
    }

    /** Only the gate before a native call can issue this refusal. No error from the callback itself qualifies. */
    static final class Paused extends IllegalStateException {

        private static final long serialVersionUID = 1L;
        final int ticks;

        private Paused(int ticks) {
            super("OC component busy");
            this.ticks = ticks;
        }

        static void check(int ticks) {
            if (ticks > 0) throw new Paused(ticks);
        }
    }

    Object[] invoke(Component target, Callback callback, Callable<Object[]> action) {
        if (inCall || !isRunning()) throw new IllegalStateException("OC component busy");
        Paused.check(remainingPause());
        drivers.check(target);
        reserveCall();
        direct = callback == null || callback.direct();
        if (!direct && synchronousCall) throw new IllegalStateException("OC synchronous call limit");
        if (!direct) synchronousCall = true;
        inCall = true;
        try {
            if (direct && callback != null && callback.limit() != Integer.MAX_VALUE) {
                consumeCallBudget(1.0 / Math.max(1, callback.limit()));
            }
            return OCValues.results(guest.values, target, runCallback(action));
        } finally {
            inCall = false;
        }
    }

    static Object[] runCallback(Callable<Object[]> action) {
        try {
            return action.call();
        } catch (FileNotFoundException missing) {
            return new Object[] { null, "file not found" };
        } catch (SecurityException denied) {
            return new Object[] { null, "access denied" };
        } catch (IOException failed) {
            return new Object[] { null, "i/o error" };
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("bad argument");
        } catch (Exception | LinkageError error) {
            // Never forward native exception text. It can contain server paths, private data or a misleading
            // busy message after the callback already modified an inventory or advanced a file descriptor.
            throw new IllegalStateException("OC component call failed");
        }
    }
}
