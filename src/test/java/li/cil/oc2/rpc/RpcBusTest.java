/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.RegistryNamespaced;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;

import li.cil.ceres.BinarySerialization;
import li.cil.oc2.api.API;
import li.cil.oc2.api.bus.device.object.Callback;
import li.cil.oc2.api.bus.device.object.LifecycleAwareDevice;
import li.cil.oc2.api.bus.device.object.ObjectDevice;
import li.cil.oc2.api.bus.device.object.Parameter;
import li.cil.oc2.api.bus.device.object.RPCDeviceDescription;
import li.cil.oc2.api.bus.device.rpc.AbstractRPCMethod;
import li.cil.oc2.api.bus.device.rpc.RPCBusContext;
import li.cil.oc2.api.bus.device.rpc.RPCDevice;
import li.cil.oc2.api.bus.device.rpc.RPCInvocation;
import li.cil.oc2.api.bus.device.rpc.RPCMethod;
import li.cil.oc2.api.bus.device.rpc.RPCMethodGroup;
import li.cil.oc2.api.bus.device.rpc.RPCTypeAdapter;
import li.cil.oc2.api.util.RobotOperationSide;
import li.cil.oc2.api.util.Side;
import li.cil.oc2.io.IOBusContext;
import li.cil.sedna.api.device.serial.SerialDevice;

/** Guest-side wire fixtures use three independent serial ports and the OC2 JSON field names. */
public class RpcBusTest {

    private static final UUID ID = UUID.fromString("12345678-0000-0000-0000-000000000001");
    private static final String BLOB = "{\"$blob\":0}";
    private static final String DESCRIPTOR = ",\"blobs\":[{\"length\":3,\"checksum\":891568578}]";
    private final Wire rpc = new Wire();
    private final Wire blob = new Wire();
    private final Wire event = new Wire();
    private final Callbacks callbacks = new Callbacks();
    private final RpcDevice device = new RpcDevice(ID, "disk", callbacks, "storage");
    private final RpcBus bus = new RpcBus(null, rpc, blob, event);

    @Test
    public void publicAnnotationsDescribeAndInvokeOnlyAllowedMethods() {
        Dice dice = new Dice();
        AtomicBoolean allowed = new AtomicBoolean(true);
        RpcDevice binding = RpcDevice.external(ID, new ObjectDevice(dice), allowed::get)
            .withAlias("left");
        assertEquals("dice", binding.type());
        bus.rebuild(List.of(binding));
        JsonArray actions = request("{\"type\":\"methods\",\"data\":\"" + ID + "\"}").getAsJsonArray("data");
        assertEquals(1, actions.size());
        JsonObject action = actions.get(0)
            .getAsJsonObject();
        assertEquals(
            "roll",
            action.get("name")
                .getAsString());
        assertEquals(
            "Roll a die.",
            action.get("description")
                .getAsString());
        assertEquals(
            "Result",
            action.get("returnValueDescription")
                .getAsString());
        JsonObject parameter = action.getAsJsonArray("parameters")
            .get(0)
            .getAsJsonObject();
        assertEquals(
            "sides",
            parameter.get("name")
                .getAsString());
        assertEquals(
            "Number of faces",
            parameter.get("description")
                .getAsString());
        assertEquals(
            6,
            request(invoke("roll", "[6]")).get("data")
                .getAsInt());
        assertEquals(
            "unknown method",
            request(invoke("javaName", "[6]")).get("data")
                .getAsString());
        rpc.message(invoke("roll", "[7]"));
        bus.step(1000);
        allowed.set(false);
        bus.tick();
        bus.step(1000);
        assertEquals(
            "target is unloaded or protected",
            rpc.one()
                .get("data")
                .getAsString());
        assertEquals(1, dice.calls);
        bus.close();
        assertEquals(1, dice.disposed);
        assertFalse(dice.rpc.sendEvent("stale", null));
    }

    @Test
    public void separateFacesOfSameTargetDoNotSharePermissionAndBothBusesDetachBeforeDisposal() {
        Dice dice = new Dice();
        RpcDevice left = RpcDevice.external(ID, new ObjectDevice(dice), () -> false);
        RpcDevice right = RpcDevice.external(new UUID(0, 1), new ObjectDevice(dice), () -> true);
        bus.rebuild(List.of(left, right));
        assertEquals(
            2,
            request("{\"type\":\"list\"}").getAsJsonArray("data")
                .size());
        assertEquals(
            "target is unloaded or protected",
            request(invoke("roll", "[4]")).get("data")
                .getAsString());
        assertEquals(0, dice.calls);
        IOBusContext io = (code, value) -> true;
        right.ioEvents()
            .mountIO(io);
        bus.close();
        assertEquals(1, dice.disposed);
        assertEquals(1, dice.rpcUnmounts);
        assertEquals(0, dice.ioUnmounts);
        right.ioEvents()
            .unmountIO(io);
        assertEquals(2, dice.disposed);
        assertEquals(1, dice.ioUnmounts);
    }

    @Test
    public void programmableMethodsAndDynamicGroupsUseTheActualInvocationAndRespectDeviceReplacement() {
        Programmable first = new Programmable();
        RpcDevice binding = RpcDevice.external(ID, first, () -> true);
        bus.rebuild(List.of(binding));
        JsonArray actions = request("{\"type\":\"methods\",\"data\":\"" + ID + "\"}").getAsJsonArray("data");
        assertEquals(2, actions.size());
        assertEquals(
            "...",
            actions.get(1)
                .getAsJsonObject()
                .getAsJsonArray("parameters")
                .get(0)
                .getAsJsonObject()
                .get("name")
                .getAsString());
        assertEquals(
            12,
            request(invoke("double", "[6]")).get("data")
                .getAsInt());
        assertEquals(
            20,
            request(invoke("dynamic", "[10]")).get("data")
                .getAsInt());
        assertEquals(
            "invalid parameter signature",
            request(invoke("dynamic", "[false]")).get("data")
                .getAsString());
        rpc.message(invoke("double", "[10]"));
        bus.step(1000);
        bus.rebuild(List.of(binding.withAlias("desk")));
        bus.tick();
        bus.step(1000);
        assertEquals(
            20,
            rpc.one()
                .get("data")
                .getAsInt());
        assertEquals(1, first.mounts);
        rpc.message(invoke("double", "[11]"));
        bus.step(1000);
        Programmable replacement = new Programmable();
        bus.rebuild(List.of(RpcDevice.external(ID, replacement, () -> true)));
        bus.tick();
        bus.step(1000);
        assertEquals(
            "unknown device",
            rpc.one()
                .get("data")
                .getAsString());
        assertEquals(3, first.calls);
        assertEquals(1, first.unmounts);
        assertEquals(0, replacement.calls);
        bus.close();
        assertEquals(1, replacement.unmounts);
    }

    @Test
    public void registeredTypesAndSideAliasesUseTheWhitelistAndItemsHidePrivateNbt() {
        RPCTypeAdapter adapter = new RPCTypeAdapter(Reading.class, new ReadingAdapter());
        API.registerRPCTypeAdapter("oc2test:reading", adapter);
        assertThrows(IllegalArgumentException.class, () -> API.registerRPCTypeAdapter("oc2test:duplicate", adapter));
        assertThrows(
            IllegalArgumentException.class,
            () -> API
                .registerRPCTypeAdapter("oc2test:nbt", new RPCTypeAdapter(NBTTagCompound.class, new ReadingAdapter())));
        Object target = new Object() {

            @Callback
            public Reading increase(Reading value, Side side, RobotOperationSide operation) {
                if (side != Side.FRONT || operation != RobotOperationSide.DOWN) throw new IllegalStateException();
                return new Reading(value.number + 1);
            }

            @Callback
            public ItemStack stack() {
                ItemStack stack = new ItemStack(new Item(), 2);
                stack.setStackDisplayName("public");
                stack.getTagCompound()
                    .setString("private", "secret");
                return stack;
            }
        };
        bus.rebuild(List.of(RpcDevice.external(ID, new ObjectDevice(target, "example"), () -> true)));
        assertEquals(
            8,
            request(invoke("increase", "[7,\"f\",2]")).get("data")
                .getAsInt());
        assertEquals(
            9,
            request(invoke("increase", "[8,3,\"d\"]")).get("data")
                .getAsInt());
        assertEquals(
            "invalid parameter signature",
            request(invoke("increase", "[8,3,\"left\"]")).get("data")
                .getAsString());
        JsonObject item = request(invoke("stack", "[]")).getAsJsonObject("data");
        assertEquals(
            2,
            item.get("count")
                .getAsInt());
        assertEquals(
            "public",
            item.get("label")
                .getAsString());
        assertFalse(
            item.toString()
                .contains("secret"));
        bus.close();
    }

    @Test
    public void invalidExtensionIsRejectedBeforeMount() {
        assertThrows(
            IllegalArgumentException.class,
            () -> RpcDevice.external(ID, new ObjectDevice(new Object()), () -> true));
        assertThrows(IllegalArgumentException.class, () -> RpcDevice.external(ID, new ObjectDevice(new Object() {

            @Callback(energy = -1)
            public void invalid() {}
        }, "bad"), () -> true));
    }

    @Test
    public void registryNameIsAnAliasForTheWholeSlotWithoutChangingItsId() {
        RegistryNamespaced registry = new RegistryNamespaced();
        Item module = new Item();
        registry.addObject(1000, "oc2:scanner_module", module);
        ItemStack stack = new ItemStack(module, 1, 3);
        stack.setStackDisplayName("custom label");
        String[] aliases = RpcDevice.itemAliases(stack, registry);
        assertArrayEquals(new String[] { "oc2:scanner_module" }, aliases);
        assertEquals(0, RpcDevice.itemAliases(new ItemStack(new Item()), registry).length);
        assertEquals(0, RpcDevice.itemAliases(null, registry).length);
        bus.rebuild(
            List.of(
                new RpcDevice(ID, "scanner", callbacks, aliases),
                new RpcDevice(ID, "speaker", new Speaker(), aliases)));
        JsonArray devices = request("{\"type\":\"list\"}").getAsJsonArray("data");
        assertEquals(1, devices.size());
        JsonObject slot = devices.get(0)
            .getAsJsonObject();
        assertEquals(
            ID.toString(),
            slot.get("deviceId")
                .getAsString());
        assertEquals(
            "[\"oc2:scanner_module\",\"scanner\",\"speaker\"]",
            slot.getAsJsonArray("typeNames")
                .toString());
        bus.close();
    }

    @Test
    public void discoveryGroupsCapabilitiesAndNeverExposesUnannotatedMethods() {
        RpcDevice extra = new RpcDevice(ID, "speaker", new Speaker());
        RpcDevice alias = device.withAlias("left");
        bus.rebuild(Arrays.asList(alias, extra, alias, new RpcDevice("empty", "noMethods", new Object())));

        rpc.message("{\"type\":\"list\",\"id\":11}");
        bus.step(1000);
        JsonObject listing = rpc.one();
        assertEquals(
            11,
            listing.get("id")
                .getAsInt());
        assertEquals(
            1,
            listing.get("gen")
                .getAsInt());
        JsonArray devices = listing.getAsJsonArray("data");
        assertEquals(1, devices.size());
        JsonObject info = devices.get(0)
            .getAsJsonObject();
        assertEquals(
            ID.toString(),
            info.get("deviceId")
                .getAsString());
        assertEquals(
            "[\"disk\",\"left\",\"speaker\",\"storage\"]",
            info.get("typeNames")
                .toString());

        JsonArray methods = request("{\"type\":\"methods\",\"data\":\"" + ID + "\"}").getAsJsonArray("data");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < methods.size(); i++) {
            JsonObject method = methods.get(i)
                .getAsJsonObject();
            String name = method.get("name")
                .getAsString();
            names.add(name);
            if ("echo".equals(name)) assertEquals(
                1,
                method.getAsJsonArray("parameters")
                    .size());
        }
        assertTrue(names.contains("beep"));
        assertTrue(names.contains("echo"));
        assertFalse(names.contains("unsafe"));
        assertFalse(names.contains("staticMethod"));
        assertFalse(names.contains("getClass"));
        assertEquals(
            "unknown method",
            request(invoke("unsafe", "[]")).get("data")
                .getAsString());
        assertEquals(
            "unknown method",
            request(invoke("getClass", "[]")).get("data")
                .getAsString());
        assertEquals(
            "ok",
            request(invoke("beep", "{}")).get("data")
                .getAsString());
    }

    @Test
    public void repeatedCallbackUsesTheLowestIdentifierAndAllAliases() {
        RpcDevice second = new RpcDevice(new UUID(0, 0), "adapter", callbacks, "left");
        bus.rebuild(Arrays.asList(device, second));
        JsonArray devices = request("{\"type\":\"list\"}").getAsJsonArray("data");
        assertEquals(1, devices.size());
        JsonObject first = devices.get(0)
            .getAsJsonObject();
        assertEquals(
            second.id()
                .toString(),
            first.get("deviceId")
                .getAsString());
        assertEquals(
            "[\"adapter\",\"disk\",\"left\",\"storage\"]",
            first.get("typeNames")
                .toString());
    }

    @Test
    public void callbacksOnlyRunOnTickAndNeverRetryAfterEnteringAHandler() {
        mount();
        rpc.message(invoke("test", "[17]"));
        bus.step(1000);
        bus.step(1000);
        assertEquals(0, callbacks.calls);
        bus.tick();
        bus.tick();
        assertEquals(1, callbacks.calls);
        bus.step(1000);
        assertEquals(
            17,
            rpc.one()
                .get("data")
                .getAsInt());

        assertEquals(
            "invalid parameter signature",
            request(invoke("test", "[1.1]")).get("data")
                .getAsString());
        assertEquals(
            "invalid parameter signature",
            request(invoke("test", "[2147483648]")).get("data")
                .getAsString());
        assertEquals(
            "failure",
            request(invoke("reject", "[1]")).get("data")
                .getAsString());
        assertEquals(2, callbacks.calls);
    }

    @Test
    public void removedDeviceCannotReceivePendingWorkOrEmitEvents() {
        mount();
        RpcContext mounted = callbacks.context;
        rpc.message(invoke("test", "[3]"));
        bus.step(1000);
        bus.rebuild(Collections.emptyList());
        bus.tick();
        bus.step(1000);
        assertEquals(
            "unknown device",
            rpc.one()
                .get("data")
                .getAsString());
        assertEquals(0, callbacks.calls);
        assertFalse(mounted.sendEvent("stale", null));
        assertFalse(device.sendEvent("stale", null));
        assertEquals(
            "devicesChanged",
            event.one()
                .get("type")
                .getAsString());
        assertEquals(1, callbacks.unmounted);
        bus.close();
        assertEquals(1, callbacks.unmounted);
    }

    @Test
    public void corruptAndMissingBinaryPayloadsAreRejectedAndChannelRecovers() {
        mount();
        String invocation = binaryCall("echo", "[" + BLOB + "]", DESCRIPTOR);
        blob.input("bad".getBytes(StandardCharsets.UTF_8));
        assertEquals(
            "payload failed its checksum",
            request(invocation).get("data")
                .getAsString());
        assertEquals(
            "payload does not match its description",
            request(invocation).get("data")
                .getAsString());
        assertEquals(0, callbacks.calls);
        blob.input(new byte[] { 'a' });
        bus.step(1000);
        blob.input(new byte[] { 'b', 'c' });
        JsonObject reply = request(invocation);
        assertEquals(
            "result",
            reply.get("type")
                .getAsString());
        assertEquals(1, callbacks.calls);
        assertEquals(
            1,
            reply.getAsJsonArray("blobs")
                .size());
        assertEquals(
            891568578L,
            reply.getAsJsonArray("blobs")
                .get(0)
                .getAsJsonObject()
                .get("checksum")
                .getAsLong());
        assertEquals(
            "[{\"$blob\":0},{\"$blob\":0}]",
            reply.get("data")
                .toString());
        assertArrayEquals(new byte[] { 'a', 'b', 'c' }, blob.takeBytes());
    }

    @Test
    public void genericOpenComputersArgumentsResolveNestedBlobReferences() {
        mount();
        blob.input(new byte[] { 'a', 'b', 'c' });
        String call = binaryCall("relay", "[\"component\",{\"data\":[" + BLOB + "]}]", DESCRIPTOR);
        JsonObject reply = request(call);
        assertEquals(
            "result",
            reply.get("type")
                .getAsString());
        assertEquals(
            BLOB,
            reply.get("data")
                .toString());
        assertArrayEquals(new byte[] { 'a', 'b', 'c' }, blob.takeBytes());
    }

    @Test
    public void exactLimitWorksAndExcessPayloadIsDrained() {
        mount();
        byte[] bytes = new byte[RpcCodec.MAX_PAYLOAD];
        Arrays.fill(bytes, (byte) 7);
        String descriptor = ",\"blobs\":[{\"length\":" + bytes.length
            + ",\"checksum\":"
            + RpcCodec.checksum(bytes)
            + "}]";
        String call = binaryCall("echo", "[" + BLOB + "]", descriptor);
        blob.input(Arrays.copyOf(bytes, bytes.length + 1));
        assertEquals(
            "error",
            request(call).get("type")
                .getAsString());
        blob.input(bytes);
        assertEquals(
            "result",
            request(call).get("type")
                .getAsString());
        assertArrayEquals(bytes, blob.takeBytes());
        assertEquals(1, callbacks.calls);
    }

    @Test
    public void resourceOwnershipTransfersOnlyAfterEncodingTheWholeReply() {
        class Files implements RpcCallbacks.ReplyOwner {

            int calls, discarded;

            @Override
            public RpcCallbacks.PendingReply beginReply() {
                return new RpcCallbacks.PendingReply() {

                    boolean committed;

                    @Override
                    public void commit() {
                        committed = true;
                    }

                    @Override
                    public void close() {
                        if (!committed) discarded++;
                    }
                };
            }

            @RpcMethod
            public Object[] open(int size) {
                calls++;
                if (size < 0) throw new IllegalArgumentException("invalid file");
                return new Object[] { calls, "x".repeat(size) };
            }
        }
        Files files = new Files();
        bus.rebuild(List.of(new RpcDevice(ID, "disk", files)));
        assertEquals(
            "message too large",
            request(invoke("open", "[" + RpcCodec.MAX_REPLY + "]")).get("data")
                .getAsString());
        assertEquals(1, files.discarded);
        assertEquals(
            "invalid file",
            request(invoke("open", "[-1]")).get("data")
                .getAsString());
        assertEquals(2, files.discarded);
        assertEquals(
            3,
            request(invoke("open", "[2]")).getAsJsonArray("data")
                .get(0)
                .getAsInt());
        assertEquals(3, files.calls);
        assertEquals(2, files.discarded);
        bus.close();
    }

    @Test
    public void suppressesOversizedAndMalformedFramesWithoutReusingOldIds() {
        mount();
        assertEquals(
            22,
            request("{\"type\":\"list\",\"id\":22}").get("id")
                .getAsInt());
        assertEquals(
            0,
            request("invalid json").get("id")
                .getAsInt());
        assertEquals(
            0,
            request("{\"type\":\"list\",\"id\":\"22\"}").get("id")
                .getAsInt());
        assertEquals(
            "error",
            request("{\"type\":\"list\",\"type\":\"list\"}").get("type")
                .getAsString());
        assertEquals(
            "error",
            request("{\"type\":\"list\",\"a\":" + "[".repeat(80) + "]".repeat(80) + "}").get("type")
                .getAsString());
        assertEquals(
            "message too large",
            request("x".repeat(4097)).get("data")
                .getAsString());
        assertEquals(
            "list",
            request("{\"type\":\"list\"}").get("type")
                .getAsString());
    }

    @Test
    public void eventsKeepDeviceIdentityAcrossAliasesAndReportBackpressure() {
        bus.rebuild(Collections.singletonList(device.withAlias("port")));
        bus.step(1000);
        assertEquals(
            "devicesChanged",
            event.one()
                .get("type")
                .getAsString());
        assertTrue(device.sendEvent("signal", 5));
        assertFalse(device.sendEvent("bad", new byte[] { 1 }));
        assertFalse(device.sendEvent("large", "a".repeat(9000)));
        event.capacity = 4;
        bus.step(1000);
        event.capacity = Integer.MAX_VALUE;
        bus.step(1000);
        List<JsonObject> messages = event.messages();
        assertEquals(2, messages.size());
        assertEquals(
            "signal",
            messages.get(0)
                .get("type")
                .getAsString());
        assertEquals(
            ID.toString(),
            messages.get(0)
                .get("deviceId")
                .getAsString());
        assertEquals(
            "eventsDropped",
            messages.get(1)
                .get("type")
                .getAsString());
        assertEquals(
            1,
            messages.get(1)
                .get("data")
                .getAsInt());
        bus.close();
        assertFalse(device.sendEvent("signal", 4));
    }

    @Test
    public void savedPendingCallAndPartiallySentReplyAreNotReplayed() {
        mount();
        blob.input(new byte[] { 'a', 'b', 'c' });
        rpc.message(binaryCall("echo", "[" + BLOB + "]", DESCRIPTOR));
        bus.step(1000);
        RpcBus resumed = resume(bus);
        resumed.tick();
        rpc.capacity = 4;
        blob.capacity = 1;
        resumed.step(1000);
        RpcBus continued = resume(resumed);
        continued.tick();
        rpc.capacity = Integer.MAX_VALUE;
        blob.capacity = Integer.MAX_VALUE;
        continued.step(1000);
        assertEquals(
            "result",
            rpc.one()
                .get("type")
                .getAsString());
        assertArrayEquals(new byte[] { 'a', 'b', 'c' }, blob.takeBytes());
        assertEquals(1, callbacks.calls);
        continued.close();
    }

    @Test
    public void changedLayoutOnSnapshotResumeInvalidatesGuestCache() {
        mount();
        ByteBuffer snapshot = BinarySerialization.serialize(bus);
        bus.close();
        RpcBus resumed = new RpcBus(null, rpc, blob, event);
        resumed.rebuild(Collections.emptyList());
        BinarySerialization.deserialize(snapshot, resumed);
        resumed.tick();
        resumed.step(1000);
        JsonObject message = event.one();
        assertEquals(
            "devicesChanged",
            message.get("type")
                .getAsString());
        assertEquals(
            2,
            message.get("gen")
                .getAsInt());
        resumed.close();
    }

    @Test
    public void localAndAbsoluteSidesRoundTrip() {
        assertEquals(ForgeDirection.WEST, RpcSide.LEFT.toGlobal(ForgeDirection.SOUTH));
        assertEquals(
            ForgeDirection.EAST,
            RpcSide.byName("l")
                .toGlobal(ForgeDirection.NORTH));
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            if (facing.offsetY != 0) continue;
            for (int index = 0; index < 6; index++) {
                ForgeDirection global = RpcSide.byIndex(index)
                    .toGlobal(facing);
                assertEquals(
                    index,
                    RpcSide.byName(global.name())
                        .toLocalIndex(facing));
            }
        }
    }

    private RpcBus resume(RpcBus source) {
        ByteBuffer state = BinarySerialization.serialize(source);
        source.close();
        RpcBus target = new RpcBus(null, rpc, blob, event);
        target.rebuild(Collections.singletonList(device));
        return BinarySerialization.deserialize(state, target);
    }

    private void mount() {
        bus.rebuild(Collections.singletonList(device));
        bus.step(1000);
        assertEquals(
            "devicesChanged",
            event.one()
                .get("type")
                .getAsString());
    }

    private JsonObject request(String text) {
        rpc.message(text);
        bus.step(1000);
        bus.tick();
        bus.step(1000);
        return rpc.one();
    }

    private static String invoke(String name, String arguments) {
        return binaryCall(name, arguments, "");
    }

    private static String binaryCall(String name, String arguments, String descriptor) {
        return "{\"type\":\"invoke\",\"id\":1,\"data\":{\"deviceId\":\"" + ID
            + "\",\"name\":\""
            + name
            + "\",\"parameters\":"
            + arguments
            + "}"
            + descriptor
            + "}";
    }

    private record Reading(int number) {}

    private static final class ReadingAdapter implements JsonSerializer<Reading>, JsonDeserializer<Reading> {

        @Override
        public JsonElement serialize(Reading value, Type type, JsonSerializationContext context) {
            return new JsonPrimitive(value.number);
        }

        @Override
        public Reading deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            return new Reading(json.getAsInt());
        }
    }

    private static final class Programmable implements RPCDevice {

        int calls;
        int mounts;
        int unmounts;

        @Override
        public String getTypeName() {
            return "math";
        }

        @Override
        public void mount(RPCBusContext context) {
            mounts++;
        }

        @Override
        public void unmount(RPCBusContext context) {
            unmounts++;
        }

        @Override
        public List<RPCMethodGroup> getMethodGroups() {
            RPCMethod twice = new AbstractRPCMethod("double", int.class, () -> int.class) {

                @Override
                protected Object invoke(Object... parameters) {
                    calls++;
                    return (Integer) parameters[0] * 2;
                }
            };
            return List.of(twice, new RPCMethodGroup() {

                @Override
                public String getName() {
                    return "dynamic";
                }

                @Override
                public Optional<RPCMethod> findOverload(RPCInvocation invocation) {
                    return twice.findOverload(invocation);
                }
            });
        }
    }

    @RPCDeviceDescription(typeName = "dice")
    @li.cil.oc2.api.bus.device.object.IODeviceDescription(name = "DICE")
    private static final class Dice implements LifecycleAwareDevice {

        private RPCBusContext rpc;
        private int calls;
        private int disposed;
        private int rpcUnmounts;
        private int ioUnmounts;

        @Callback(name = "roll", synchronize = false, description = "Roll a die.", returnValueDescription = "Result")
        public int javaName(@Parameter(value = "sides", description = "Number of faces") int sides) {
            calls++;
            return sides;
        }

        @li.cil.oc2.api.bus.device.object.IOCallback(0)
        public void roll() {}

        @Override
        public void onDeviceMounted(RPCBusContext context) {
            rpc = context;
        }

        @Override
        public void onDeviceUnmounted(RPCBusContext context) {
            assertSame(rpc, context);
            rpcUnmounts++;
        }

        @Override
        public void onIODeviceUnmounted(li.cil.oc2.api.bus.device.io.IOBusContext context) {
            ioUnmounts++;
        }

        @Override
        public void onDeviceDisposed() {
            disposed++;
        }
    }

    private static final class Callbacks implements RpcEventSource {

        private RpcContext context;
        private int calls;
        private int unmounted;

        @Override
        public void mountRpc(RpcContext context) {
            this.context = context;
        }

        @Override
        public void unmountRpc(RpcContext context) {
            assertSame(this.context, context);
            unmounted++;
        }

        public void unsafe() {
            throw new AssertionError();
        }

        @RpcMethod
        public static void staticMethod() {
            throw new AssertionError();
        }

        @RpcMethod("test")
        public int number(int value) {
            calls++;
            return value;
        }

        @RpcMethod
        public void reject(int value) {
            calls++;
            throw new IllegalArgumentException("failure");
        }

        @RpcMethod
        public void reject(Object value) {
            throw new AssertionError();
        }

        @RpcMethod
        public Object[] echo(RpcContext context, byte[] value) {
            assertSame(this.context, context);
            calls++;
            return new Object[] { value, value };
        }

        @RpcMethod
        public Object relay(String component, Object... args) {
            assertEquals("component", component);
            return ((List<?>) ((Map<?, ?>) args[0]).get("data")).get(0);
        }
    }

    private static final class Speaker {

        @RpcMethod
        public String beep() {
            return "ok";
        }
    }

    private static final class Wire implements SerialDevice {

        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private int capacity = Integer.MAX_VALUE;
        private byte[] input = new byte[0];
        private int offset;

        void message(String text) {
            input(("\0" + text + "\0").getBytes(StandardCharsets.UTF_8));
        }

        void input(byte[] bytes) {
            assertEquals(input.length, offset);
            input = bytes;
            offset = 0;
        }

        @Override
        public int read() {
            return offset == input.length ? -1 : input[offset++] & 0xFF;
        }

        @Override
        public boolean canPutByte() {
            return capacity > 0;
        }

        @Override
        public void putByte(byte value) {
            output.write(value);
            capacity--;
        }

        byte[] takeBytes() {
            byte[] data = output.toByteArray();
            output.reset();
            return data;
        }

        List<JsonObject> messages() {
            String text = new String(takeBytes(), StandardCharsets.UTF_8);
            assertTrue(text.startsWith("\0"));
            assertTrue(text.endsWith("\0"));
            List<JsonObject> messages = new ArrayList<>();
            for (String line : text.split("\0")) {
                if (!line.isEmpty()) messages.add(
                    new JsonParser().parse(line)
                        .getAsJsonObject());
            }
            return messages;
        }

        JsonObject one() {
            List<JsonObject> messages = messages();
            assertEquals(1, messages.size());
            return messages.get(0);
        }
    }
}
