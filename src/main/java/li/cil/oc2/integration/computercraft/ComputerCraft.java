/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computercraft;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.Loader;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkDevices;

/**
 * Optional ComputerCraft 1.75 integration. Use its public peripheral provider API, without linking
 * the common network classes to the optional mod or shipping a copy of that mod's API.
 */
public final class ComputerCraft {

    private static final String CONFIG = "oc2:ccSerial";
    private static final Map<DeviceTile, Socket> SOCKETS = new IdentityHashMap<>();
    private static Api api;

    private ComputerCraft() {}

    public static void initialize() {
        if (api != null || !Loader.isModLoaded("ComputerCraft")) return;
        try {
            Api candidate = new Api();
            candidate.register();
            api = candidate;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            OC2.LOG.warn("Unable to register the optional ComputerCraft serial peripheral", e);
        }
    }

    private static TileEntity attachedComputer(DeviceTile connector, ForgeDirection back) {
        World world = connector.getWorldObj();
        int x = connector.xCoord + back.offsetX;
        int y = connector.yCoord + back.offsetY;
        int z = connector.zCoord + back.offsetZ;
        if (world == null || !world.blockExists(x, y, z)) return null;
        TileEntity host = world.getTileEntity(x, y, z);
        return host != null && !host.isInvalid() && api.computer.isInstance(host) ? host : null;
    }

    private static Object peripheral(World world, int x, int y, int z, int side) {
        if (api == null || world == null || world.isRemote || side < 0 || side >= 6 || !world.blockExists(x, y, z))
            return null;
        if (!(world.getTileEntity(x, y, z) instanceof DeviceTile connector) || connector.getWorldObj() != world
            || connector.isInvalid()
            || !"network_connector".equals(connector.kind())) return null;
        ForgeDirection back = connector.facing()
            .getOpposite();
        if (back.ordinal() != side) return null;
        TileEntity host = attachedComputer(connector, back);
        Socket current = SOCKETS.get(connector);
        if (current != null) {
            if (current.host == host && current.back == back) return current.proxy;
            unload(connector);
        }
        if (host == null) return null;
        Socket socket = new Socket(host, back, connector.privateData());
        SOCKETS.put(connector, socket);
        NetworkDevices.bind(
            connector,
            direction -> direction == back,
            frame -> { if (socket.valid(connector)) socket.device.port.receive(world.getTotalWorldTime(), frame); });
        return socket.proxy;
    }

    /** A connector may reload while its host stays in a neighboring chunk. CC scans only on neighbor updates. */
    public static void refresh(DeviceTile connector) {
        if (api == null || SOCKETS.containsKey(connector)) return;
        TileEntity host = attachedComputer(
            connector,
            connector.facing()
                .getOpposite());
        if (host != null) {
            connector.getWorldObj()
                .notifyBlockOfNeighborChange(host.xCoord, host.yCoord, host.zCoord, connector.getBlockType());
        }
    }

    public static void tick(DeviceTile connector) {
        Socket socket = SOCKETS.get(connector);
        if (socket == null) return;
        if (!socket.valid(connector)) {
            unload(connector);
            return;
        }
        socket.save(connector);
        byte[] frame = socket.device.port.transmit(
            connector.getWorldObj()
                .getTotalWorldTime());
        if (frame != null) NetworkDevices.transmit(connector, frame);
    }

    public static void unload(DeviceTile connector) {
        Socket socket = SOCKETS.remove(connector);
        if (socket != null) {
            NetworkDevices.unbind(connector);
            socket.close();
            socket.save(connector);
        }
    }

    public static void shutdown() {
        for (Socket socket : SOCKETS.values()) socket.close();
        SOCKETS.clear();
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> SerialPeripheral.TYPE;
            default -> throw new UnsupportedOperationException(method.getName());
        };
    }

    /** All reflective lookups are resolved during initialization, never during a serial transfer. */
    private static final class Api {

        private final Class<?> computer;
        private final Class<?> peripheral;
        private final Constructor<? extends Exception> error;
        private final Method attachmentName;
        private final Method queueEvent;

        private Api() throws ReflectiveOperationException {
            computer = Class.forName(
                "dan200.computercraft.shared.computer.blocks.TileComputer",
                false,
                ComputerCraft.class.getClassLoader());
            peripheral = Class.forName("dan200.computercraft.api.peripheral.IPeripheral");
            Class<?> access = Class.forName("dan200.computercraft.api.peripheral.IComputerAccess");
            error = Class.forName("dan200.computercraft.api.lua.LuaException")
                .asSubclass(Exception.class)
                .getConstructor(String.class);
            attachmentName = access.getMethod("getAttachmentName");
            queueEvent = access.getMethod("queueEvent", String.class, Object[].class);
        }

        private void register() throws ReflectiveOperationException {
            Class<?> provider = Class.forName("dan200.computercraft.api.peripheral.IPeripheralProvider");
            provider.getMethod("getPeripheral", World.class, int.class, int.class, int.class, int.class);
            Object handler = Proxy
                .newProxyInstance(provider.getClassLoader(), new Class<?>[] { provider }, (proxy, method, args) -> {
                    if ("getPeripheral".equals(method.getName())) {
                        return peripheral((World) args[0], (int) args[1], (int) args[2], (int) args[3], (int) args[4]);
                    }
                    return objectMethod(proxy, method, args);
                });
            Class.forName("dan200.computercraft.api.ComputerCraftAPI")
                .getMethod("registerPeripheralProvider", provider)
                .invoke(null, handler);
        }
    }

    // One stable IPeripheral identity per live connector and computer pair. The CC worker never reads world state.
    private static final class Socket implements InvocationHandler {

        private final TileEntity host;
        private final ForgeDirection back;
        private final SerialPeripheral device = new SerialPeripheral();
        private final Set<Object> attached = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Object proxy;
        private boolean closed;

        Socket(TileEntity host, ForgeDirection back, NBTTagCompound settings) {
            this.host = host;
            this.back = back;
            device.port.loadConfiguration(
                settings.hasKey(CONFIG, 10) ? settings.getCompoundTag(CONFIG) : new NBTTagCompound());
            device.port.setListener(this::queueData);
            proxy = Proxy.newProxyInstance(api.peripheral.getClassLoader(), new Class<?>[] { api.peripheral }, this);
        }

        boolean valid(DeviceTile connector) {
            return !connector.isInvalid() && connector.facing()
                .getOpposite() == back && attachedComputer(connector, back) == host;
        }

        void save(DeviceTile connector) {
            NBTTagCompound settings = device.port.takeChangedConfiguration();
            if (settings == null) return;
            connector.privateData()
                .setTag(CONFIG, settings);
            connector.markDirty();
        }

        synchronized void close() {
            closed = true;
            attached.clear();
            device.port.setListener(null);
        }

        private void queueData() {
            Object[] listeners;
            synchronized (this) {
                listeners = attached.toArray();
            }
            for (Object listener : listeners) {
                try {
                    Object name = api.attachmentName.invoke(listener);
                    api.queueEvent.invoke(listener, SerialPeripheral.DATA_EVENT, new Object[] { name });
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // CC can detach an access object while an event is being delivered.
                    synchronized (this) {
                        if (!attached.remove(listener)) continue;
                    }
                    OC2.LOG.warn("ComputerCraft stopped accepting OC2 serial events", e);
                }
            }
        }

        @Override
        public synchronized Object invoke(Object self, Method method, Object[] args) throws Exception {
            return switch (method.getName()) {
                case "getType" -> SerialPeripheral.TYPE;
                case "getMethodNames" -> device.methods();
                case "attach" -> {
                    if (!closed) attached.add(args[0]);
                    yield null;
                }
                case "detach" -> {
                    attached.remove(args[0]);
                    yield null;
                }
                case "callMethod" -> {
                    if (closed || !attached.contains(args[0]))
                        throw api.error.newInstance("Serial peripheral detached");
                    try {
                        yield device.call((int) args[2], (Object[]) args[3]);
                    } catch (IllegalArgumentException e) {
                        throw api.error.newInstance(e.getMessage());
                    }
                }
                default -> objectMethod(self, method, args);
            };
        }
    }
}
