/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;

import li.cil.oc.Settings;
import li.cil.oc.api.Network;
import li.cil.oc.api.driver.DeviceInfo;
import li.cil.oc.api.driver.DeviceInfo.DeviceAttribute;
import li.cil.oc.api.driver.DeviceInfo.DeviceClass;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.Node;
import li.cil.oc.api.network.Packet;
import li.cil.oc2.Config;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOEventSource;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

/** OC2's wired modem. Native OC packets and optionally encapsulated Ethernet share the same OC-assigned address. */
@IODeviceDescription(name = "OCBRDG")
public final class GuestDevice extends GuestCalls implements IOEventSource {

    private static final int ETHERNET_PORT = 0x4F43;
    private static final String ETHERNET_TAG = "oc2:ethernet";
    private static final byte[] ETHERNET_BYTES = ETHERNET_TAG.getBytes(StandardCharsets.US_ASCII);
    private static final int FRAME_LIMIT = 32;
    private static final String[] INFO_FIELDS = { DeviceAttribute.Class, DeviceAttribute.Description,
        DeviceAttribute.Vendor, DeviceAttribute.Product, DeviceAttribute.Version, DeviceAttribute.Serial,
        DeviceAttribute.Capacity, DeviceAttribute.Size, DeviceAttribute.Clock, DeviceAttribute.Width };
    private final Set<Integer> ports = new HashSet<>();
    private final WakeMessage wake = new WakeMessage();
    private int inbound;
    private int outbound;
    private IOBusContext ioContext;
    private final IOReply ioReply = new IOReply();

    GuestDevice(NativeBridge bridge) {
        super(bridge);
    }

    @Override
    public void mountIO(IOBusContext context) {
        ioContext = context;
    }

    @Override
    public void unmountIO(IOBusContext context) {
        if (ioContext == context) ioContext = null;
    }

    void wake(int count) {
        if (ioContext != null) ioContext.sendEvent(1, count);
    }

    @Override
    void reset() {
        super.reset();
        ports.clear();
        ioReply.clear();
    }

    void resetFrameBudget() {
        inbound = 0;
        outbound = 0;
    }

    void save(NBTTagCompound tag) {
        if (!bridge.wired()) return;
        wake.save(tag);
        int[] opened = new int[ports.size()];
        int index = 0;
        for (int port : ports) opened[index++] = port;
        tag.setIntArray("ports", opened);
    }

    void restore(NBTTagCompound tag, boolean powered) {
        if (!bridge.wired()) return;
        wake.restore(tag);
        if (!powered) return;
        int max = maxOpenPorts();
        for (int port : tag.getIntArray("ports")) {
            if (ports.size() >= max) break;
            if (port > 0 && port <= 65535) ports.add(port);
        }
    }

    @RpcMethod
    public String getAddress() {
        if (!bridge.wired()) return null;
        if (!bridge.connected()) throw new IllegalStateException("OC network disconnected");
        return bridge.node.address();
    }

    @RpcMethod
    public boolean isWireless() {
        return false;
    }

    @RpcMethod
    public boolean isWired() {
        return bridge.wired();
    }

    @RpcMethod
    public int maxPacketSize() {
        if (!bridge.wired()) return 0;
        return Math.min(
            16384,
            Settings.get()
                .maxNetworkPacketSize());
    }

    @RpcMethod
    public int maxOpenPorts() {
        if (!bridge.wired()) return 0;
        int[] limits = Settings.get()
            .maxOpenPorts();
        return limits.length == 0 ? 0 : Math.max(0, Math.min(65535, limits[0]));
    }

    /** Expensive third-party metadata belongs to computer.getDeviceInfo(), never routine component discovery. */
    @RpcMethod
    public Map<String, Map<String, String>> getDeviceInfo() {
        Map<String, Map<String, String>> devices = new LinkedHashMap<>();
        if (!bridge.connected()) return devices;
        if (bridge.wired()) {
            Map<String, String> modem = new LinkedHashMap<>();
            modem.put(DeviceAttribute.Class, DeviceClass.Network);
            modem.put(DeviceAttribute.Description, "Ethernet controller");
            modem.put(DeviceAttribute.Vendor, "OpenComputers II");
            modem.put(DeviceAttribute.Product, "OC2");
            modem.put(DeviceAttribute.Capacity, Integer.toString(maxPacketSize()));
            modem.put(DeviceAttribute.Size, Integer.toString(maxOpenPorts()));
            int parts = Math.min(
                OCValues.MAX_ARGS,
                Settings.get()
                    .maxNetworkPacketParts());
            modem.put(DeviceAttribute.Width, Integer.toString(parts));
            devices.put(getAddress(), modem);
        }
        if (!Config.allowOCComponents) return devices;
        int remaining = 16 * 1024;
        int inspected = 0;
        for (Node node : bridge.node.reachableNodes()) {
            if (!(node instanceof Component component) || !(node.host() instanceof DeviceInfo provider)) continue;
            try {
                if (!visible(component) || component.address()
                    .length() > 128) continue;
                if (++inspected > 64) break;
                bridge.drivers.check(component);
                Map<String, String> fields = deviceFields(provider.getDeviceInfo());
                if (fields.isEmpty() || !visible(component)) continue;
                for (String value : fields.values()) remaining -= value.length();
                if (remaining < 0) break;
                devices.put(component.address(), fields);
            } catch (RuntimeException | LinkageError ignored) {
                // A failed driver or a protected adapter must not hide information about unrelated devices.
            }
        }
        return devices;
    }

    static Map<String, String> deviceFields(Map<?, ?> raw) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (raw != null) {
            for (String key : INFO_FIELDS) {
                if (raw.get(key) instanceof String value && !value.isEmpty() && value.length() <= 256) {
                    fields.put(key, value);
                }
            }
        }
        return fields;
    }

    private static int checkPort(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Invalid OC port");
        return port;
    }

    @RpcMethod(parameters = "port")
    public boolean open(int port) {
        Boolean result = tryOpen(port);
        if (result == null) throw new IllegalStateException("Too many open OC ports");
        return result;
    }

    /** Preserve the original boolean RPC and expose OC1's separate duplicate, full and invalid-port outcomes. */
    @RpcMethod(parameters = "port")
    public Object[] openPort(int port) {
        Boolean result = tryOpen(port);
        return result == null ? new Object[] { null, "too many open ports" } : new Object[] { result };
    }

    private Boolean tryOpen(int port) {
        if (isOpen(port)) return false;
        if (ports.size() >= maxOpenPorts()) return null;
        ports.add(port);
        bridge.host.changed();
        return true;
    }

    @RpcMethod(parameters = "port")
    public boolean isOpen(int port) {
        return ports.contains(checkPort(port));
    }

    @RpcMethod
    public boolean close() {
        if (ports.isEmpty()) return false;
        ports.clear();
        bridge.host.changed();
        return true;
    }

    @RpcMethod(parameters = "port")
    public boolean close(int port) {
        if (!ports.remove(checkPort(port))) return false;
        bridge.host.changed();
        return true;
    }

    @RpcMethod
    public Object[] getWakeMessage() {
        if (!bridge.wired()) throw new IllegalStateException("No wired modem");
        return wake.get();
    }

    @RpcMethod
    public Object[] setWakeMessage() {
        return setWakeMessage(null, null);
    }

    @RpcMethod(parameters = "message")
    public Object[] setWakeMessage(Object message) {
        return setWakeMessage(message, null);
    }

    @RpcMethod(parameters = { "message", "fuzzy" })
    public Object[] setWakeMessage(Object message, Boolean fuzzy) {
        if (!bridge.wired()) throw new IllegalStateException("No wired modem");
        Object[] previous = wake.set(message, fuzzy);
        bridge.host.changed();
        return previous;
    }

    @RpcMethod(parameters = { "address", "port" })
    public boolean send(String address, int port) {
        return send(address, port, EMPTY);
    }

    @RpcMethod(parameters = { "address", "port", "data" })
    public boolean send(String address, int port, Object[] data) {
        if (address == null || address.isEmpty() || address.length() > 128) {
            throw new IllegalArgumentException("Invalid OC address");
        }
        return transmit(address, checkPort(port), OCValues.packet(data));
    }

    @RpcMethod(parameters = "port")
    public boolean broadcast(int port) {
        return broadcast(port, EMPTY);
    }

    @RpcMethod(parameters = { "port", "data" })
    public boolean broadcast(int port, Object[] data) {
        return transmit(null, checkPort(port), OCValues.packet(data));
    }

    private boolean transmit(String destination, int port, Object[] data) {
        if (!bridge.wired() || !bridge.isRunning() || outbound >= FRAME_LIMIT) return false;
        Packet packet = Network.newPacket(getAddress(), destination, port, data);
        if (packet == null || packet.size() > maxPacketSize()) return false;
        outbound++;
        // Pass directed packets to reachable switches, too. OC filters the final destination at the receiver.
        bridge.node.sendToReachable("network.message", packet);
        return true;
    }

    @RpcMethod(parameters = "data")
    public boolean signal(Object[] data) {
        if (!bridge.wired() || !bridge.isRunning() || outbound >= FRAME_LIMIT) return false;
        Object[] fields = OCValues.packet(data);
        Object[] args = new Object[fields.length + 1];
        args[0] = "oc2_message";
        System.arraycopy(fields, 0, args, 1, fields.length);
        outbound++;
        bridge.node.sendToReachable("computer.signal", args);
        return true;
    }

    @RpcMethod
    public Object[] pullSignal() {
        return bridge.pullSignal();
    }

    void receive(Node source, Packet packet) {
        if (inbound >= FRAME_LIMIT || packet.source() == null
            || packet.source()
                .equals(getAddress())
            || packet.destination() != null && !packet.destination()
                .equals(getAddress())
            || packet.size() > maxPacketSize()) return;
        Object[] fields = packet.data();
        if (fields == null || fields.length > OCValues.MAX_ARGS - 4) return;
        if (!bridge.isRunning()) {
            // OC closes all ports on shutdown. Wake packets deliberately do not require a listening port.
            if (wake.matches(fields) && bridge.mayWake(source, packet)) {
                inbound++;
                bridge.start();
            }
            return;
        }
        if (Config.allowOCFrames && packet.port() == ETHERNET_PORT
            && fields.length == 2
            && (ETHERNET_TAG.equals(fields[0]) || fields[0] instanceof byte[]tag && Arrays.equals(ETHERNET_BYTES, tag))
            && fields[1] instanceof byte[]frame
            && validFrame(frame)) {
            inbound++;
            NetworkDevices.receiveOCFrame(bridge.host, frame.clone());
            return;
        }
        if (!ports.contains(packet.port())) return;
        Object[] args = new Object[fields.length + 4];
        args[0] = getAddress();
        args[1] = packet.source();
        args[2] = packet.port();
        args[3] = 0;
        System.arraycopy(fields, 0, args, 4, fields.length);
        inbound++;
        bridge.signal("modem_message", args);
    }

    boolean sendFrame(byte[] frame) {
        if (!Config.allowOCFrames || !validFrame(frame)) return false;
        try {
            return transmit(null, ETHERNET_PORT, new Object[] { ETHERNET_TAG, frame.clone() });
        } catch (IllegalArgumentException ignored) {
            // The OC network can have a smaller MTU or a lower packet part limit than Sedna's NIC.
            return false;
        }
    }

    private static boolean validFrame(byte[] frame) {
        return frame != null && frame.length >= 14 && frame.length <= 9018;
    }

    // Both architectures implement these calls on the main thread. The Z80 does not need a JSON parser.
    @IOCallback(0x01)
    public void addressIO(IOOutputStream out) throws IOException {
        if (bridge.wired()) out.writeString(getAddress());
    }

    @IOCallback(0x02)
    public void openIO(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(open(args.readU16()) ? 1 : 0);
    }

    @IOCallback(0x03)
    public void closeIO(IOInputStream args, IOOutputStream out) throws IOException {
        int port = args.readU16();
        out.writeU8((port == 0 ? close() : close(port)) ? 1 : 0);
    }

    @IOCallback(0x04)
    public void isOpenIO(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(isOpen(args.readU16()) ? 1 : 0);
    }

    @IOCallback(0x05)
    public void sendIO(IOInputStream args, IOOutputStream out) throws IOException {
        int port = args.readU16();
        String address = args.readString();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (int b = args.read(); b >= 0; b = args.read()) data.write(b);
        Object[] fields = { data.toByteArray() };
        out.writeU8((address.isEmpty() ? broadcast(port, fields) : send(address, port, fields)) ? 1 : 0);
    }

    @IOCallback(0x06)
    public void pullIO(IOOutputStream out) throws IOException {
        ioReply.begin(pullSignal(), out);
    }

    @IOCallback(0x07)
    public void componentIO(IOInputStream args, IOOutputStream out) throws IOException {
        int index = args.readU16();
        for (Map.Entry<String, String> entry : list().entrySet()) {
            if (index-- != 0) continue;
            out.writeString(entry.getKey());
            out.writeU8(0);
            out.writeString(entry.getValue());
            break;
        }
    }

    @IOCallback(0x08)
    public void methodIO(IOInputStream args, IOOutputStream out) throws IOException {
        int index = args.readU16();
        for (Map.Entry<String, Boolean> entry : methods(args.readString()).entrySet()) {
            if (index-- != 0) continue;
            out.writeU8(entry.getValue() ? 1 : 0);
            out.writeString(entry.getKey());
            break;
        }
    }

    @IOCallback(0x09)
    public void callIO(IOInputStream args, IOOutputStream out) throws IOException {
        ioReply.begin(call(args.readString(), args.readString(), IOReply.arguments(args)), out);
    }

    @IOCallback(0x0A)
    public void nextIO(IOOutputStream out) throws IOException {
        ioReply.next(out);
    }

    @IOCallback(0x0B)
    public void signalIO(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(signal(IOReply.arguments(args)) ? 1 : 0);
    }

    @IOCallback(0x0C)
    public void valueIO(IOInputStream args, IOOutputStream out) throws IOException {
        String token = args.readString();
        String method = args.readString();
        Object[] fields = IOReply.arguments(args);
        ioReply.begin(method.isEmpty() ? valueInvoke(token, fields) : valueCall(token, method, fields), out);
    }

    @IOCallback(0x0D)
    public void disposeIO(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(valueDispose(args.readString()) ? 1 : 0);
    }
}
