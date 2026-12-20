/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.interfaces.tileentity.IBasicEnergyContainer;
import li.cil.oc.api.API;
import li.cil.oc.api.detail.Builder;
import li.cil.oc.api.detail.NetworkAPI;
import li.cil.oc.api.machine.Arguments;
import li.cil.oc.api.machine.Context;
import li.cil.oc.api.machine.Value;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.Environment;
import li.cil.oc.api.network.ManagedEnvironment;
import li.cil.oc.api.network.Visibility;
import li.cil.oc.api.prefab.AbstractValue;
import li.cil.oc.integration.gregtech.DriverEnergyContainer;
import li.cil.oc.integration.vanilla.ConverterNBT$;
import li.cil.oc.server.component.HandleValue;
import li.cil.oc.server.driver.CompoundBlockEnvironment;
import li.cil.oc.server.driver.Registry;
import li.cil.oc.server.machine.ArgumentsImpl;
import li.cil.oc.server.machine.Callbacks;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import scala.Tuple2;
import scala.collection.mutable.WrappedArray;

/**
 * Exercises the OC version on the GTNH classpath. Network endpoints and the GT machine are fixtures.
 * The native callbacks, argument and NBT converters, AE crafting status and file handle are real OC objects.
 */
public class OCInteropTest {

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }

    private final Component owner = proxy(
        Component.class,
        (endpoint, method, args) -> {
            throw new AssertionError("Unexpected network access in callback conversion: " + method.getName());
        });

    private static Arguments arguments(Object... data) {
        return new ArgumentsImpl(WrappedArray.make(OCValues.arguments(null, data)));
    }

    private static Component component(String name, Environment host) {
        return proxy(Component.class, (endpoint, method, args) -> switch (method.getName()) {
            case "name" -> name;
            case "host" -> host;
            case "reachability" -> Visibility.Network;
            case "setVisibility" -> null;
            default -> throw new AssertionError(method);
        });
    }

    @Test
    public void aPublicAdapterNameCannotHideRestrictedCallbacks() {
        assertTrue(GuestCalls.allowed(component("me_interface", null)));
        for (String name : new String[] { "command_block", "debug", "internet" }) {
            Component child = component(name, null);
            assertFalse(GuestCalls.allowed(child));
            ManagedEnvironment driver = proxy(ManagedEnvironment.class, (environment, method, args) -> {
                if (method.getName()
                    .equals("node")) return child;
                if (method.getName()
                    .equals("canUpdate")) return false;
                throw new AssertionError(method);
            });
            Builder.ComponentBuilder builder = proxy(Builder.ComponentBuilder.class, (obj, method, args) -> owner);
            Builder.NodeBuilder node = proxy(Builder.NodeBuilder.class, (obj, method, args) -> builder);
            NetworkAPI previous = API.network;
            CompoundBlockEnvironment compound;
            try {
                API.network = proxy(NetworkAPI.class, (obj, method, args) -> node);
                compound = new CompoundBlockEnvironment(
                    "machine",
                    WrappedArray.make(new Object[] { new Tuple2<>("driver", driver) }));
            } finally {
                API.network = previous;
            }
            assertFalse(GuestCalls.allowed(component("machine", compound)));
        }
    }

    @Test
    public void nativeAEFilterAndRedstoneIndicesWorkWithBothNumberTypes() {
        Map<String, Object> mask = new HashMap<>();
        mask.put("0", 15);
        mask.put("1", 7);
        mask.put("01", "literal");
        Arguments args = arguments(Arrays.asList("minecraft:stone", "minecraft:iron_ingot"), mask);
        // OC NetworkControl.getItemsInNetworkById uses Integer keys. Other drivers use Lua doubles.
        assertEquals(
            "minecraft:stone",
            args.checkTable(0)
                .get(1));
        assertEquals(
            "minecraft:iron_ingot",
            args.checkTable(0)
                .get(2.0));
        assertEquals(
            15,
            args.checkTable(1)
                .get(0.0));
        assertEquals(
            7,
            args.checkTable(1)
                .get(1));
        assertEquals(
            "literal",
            args.checkTable(1)
                .get("01"));
    }

    @Test
    public void sensorLinesMultipleReturnsAndBinaryDataSurviveNativeConversion() {
        String[] lines = { "§aActive", "储能 123 EU" };
        byte[] binary = { 0, (byte) 0xFF, 13, 10 };
        Object[] nativeResult = Registry.convert(new Object[] { lines, null, binary, Long.MAX_VALUE, null });
        Object[] reply = OCValues.results(null, owner, nativeResult);
        assertEquals(5, reply.length);
        assertArrayEquals(lines, (Object[]) reply[0]);
        assertEquals(Long.MAX_VALUE, reply[3]);
        assertArrayEquals(binary, (byte[]) reply[2]);
        assertNotSame(binary, reply[2]);
        Arguments input = arguments(reply);
        assertEquals(
            "储能 123 EU",
            input.checkTable(0)
                .get(2));
        assertArrayEquals(binary, input.checkByteArray(2));
        assertEquals(Long.MAX_VALUE, input.checkLong(3));
        assertEquals("default", input.optString(1, "default"));
        assertEquals("default", input.optString(4, "default"));
    }

    @Test
    public void nativeEnergyDriverKeepsExactUnsignedStrings() {
        IBasicEnergyContainer tile = proxy(IBasicEnergyContainer.class, (obj, method, args) -> {
            if (method.getName()
                .equals("getStoredEU")) return -1L;
            throw new AssertionError(method);
        });
        // Only supply the builder used by ManagedTileEntityEnvironment during construction.
        Builder.ComponentBuilder component = proxy(Builder.ComponentBuilder.class, (obj, method, args) -> owner);
        Builder.NodeBuilder node = proxy(Builder.NodeBuilder.class, (obj, method, args) -> component);
        DriverEnergyContainer.Environment environment;
        NetworkAPI previous = API.network;
        try {
            API.network = proxy(NetworkAPI.class, (obj, method, args) -> node);
            environment = new DriverEnergyContainer.Environment(tile);
        } finally {
            API.network = previous;
        }
        Object[] reply = Callbacks.apply(environment)
            .apply("getStoredEUString")
            .apply(environment, null, arguments());
        assertArrayEquals(
            new Object[] { "18446744073709551615" },
            OCValues.results(null, owner, Registry.convert(reply)));
    }

    @Test
    public void nativeAeSubscriptionNbtBecomesNestedSignalTables() {
        NBTTagCompound change = new NBTTagCompound();
        change.setString("name", "minecraft:stone");
        change.setLong("size", 3_000_000_000L);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setByteArray("binary", new byte[] { 0, -1, 2 });
        change.setTag("tag", tag);
        // OC registers this converter during init. Test it without starting a mod loader.
        int index = Registry.converters()
            .size();
        Registry.converters()
            .$plus$eq(ConverterNBT$.MODULE$);
        Object[] signal;
        try {
            signal = OCValues.signal(new Object[] { "network_item_changed", "sender", change });
        } finally {
            Registry.converters()
                .remove(index);
        }
        Map<?, ?> data = (Map<?, ?>) signal[2];
        assertEquals("minecraft:stone", data.get("name"));
        assertEquals(3_000_000_000L, data.get("size"));
        assertArrayEquals(new byte[] { 0, -1, 2 }, (byte[]) ((Map<?, ?>) data.get("tag")).get("binary"));
    }

    @Test
    public void actualAeCraftingStatusIsScopedToTheGuestAndIssuingComponent() throws Exception {
        // This is a private Scala class in OC's NetworkControl. No AE network or crafting request is created.
        Value status = Class.forName("li.cil.oc.integration.appeng.NetworkControl$CraftingStatus")
            .asSubclass(Value.class)
            .getConstructor()
            .newInstance();
        ValueTable table = new ValueTable(null, item -> item == owner);
        Object[] reply = OCValues.results(null, owner, new Object[] { new HandleValue("native", 42) });
        assertEquals(42, reply[0]);
        Object[] nested = Registry.convert(new Object[] { Collections.singletonMap("status", status) });
        Map<?, ?> map = (Map<?, ?>) OCValues.results(table, owner, nested)[0];
        Map<?, ?> reference = (Map<?, ?>) map.get("status");
        String token = (String) reference.get(ValueTable.KEY);
        assertSame(status, OCValues.arguments(table, new Object[] { reference })[0]);
        assertSame(
            owner,
            table.get(token)
                .owner());
        Value handle = table.get(token)
            .value();
        Object[] result = Callbacks.apply(handle)
            .apply("isDone")
            .apply(handle, null, arguments());
        assertArrayEquals(
            new Object[] { false, "computing" },
            OCValues.results(table, owner, Registry.convert(result)));
        ValueTable other = new ValueTable(null, item -> true);
        assertThrows(IllegalArgumentException.class, () -> OCValues.arguments(other, new Object[] { reference }));
        table.disconnected(owner);
        assertThrows(IllegalArgumentException.class, () -> table.get(token));
    }

    @Test
    public void failedRepliesDoNotLeakNewValuesOrInvalidatePriorHandles() {
        AtomicBoolean visible = new AtomicBoolean(true);
        ValueTable table = new ValueTable(null, item -> visible.get());
        TrackingValue existing = new TrackingValue();
        TrackingValue pending = new TrackingValue();
        String token = table.wrap(owner, existing)
            .get(ValueTable.KEY);
        Object[] tooLarge = { existing, pending, new byte[300 * 1024] };
        assertThrows(IllegalArgumentException.class, () -> OCValues.results(table, owner, tooLarge));
        assertEquals(1, pending.released);
        assertEquals(0, existing.released);
        assertSame(
            existing,
            table.get(token)
                .value());
        visible.set(false);
        assertThrows(IllegalStateException.class, () -> table.get(token));
        assertFalse(table.dispose(token));
        table.clear();
        assertEquals(1, existing.released);
        assertEquals(1, pending.released);
    }

    @Test
    public void modemAndSignalBoundsRejectHostObjectsAndKeepBinaryPacketsIndependent() {
        byte[] original = { 0, 1, (byte) 255 };
        Object[] packet = OCValues.packet(new Object[] { null, "ping", true, original });
        original[1] = 9;
        assertTrue((boolean) packet[2]);
        assertArrayEquals(new byte[] { 0, 1, -1 }, (byte[]) packet[3]);
        assertThrows(IllegalArgumentException.class, () -> OCValues.packet(new Object[] { owner }));
        assertThrows(IllegalArgumentException.class, () -> OCValues.packet(new Object[OCValues.MAX_ARGS + 1]));
        assertThrows(IllegalArgumentException.class, () -> OCValues.signal(new Object[] { new byte[17 * 1024] }));
        assertThrows(IllegalArgumentException.class, () -> arguments(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> arguments(Collections.singletonMap("$blob", 1)));
    }

    @Test
    public void pagedMlapiResultsKeepBinaryNilAndExactLongs() throws IOException {
        byte[] binary = new byte[200];
        Arrays.fill(binary, (byte) 0xFE);
        Object[] result = { Long.MIN_VALUE, null, Long.MAX_VALUE, binary, binary, binary, -42, 0.125,
            Collections.singletonMap("name", "储能") };
        IOReply reply = new IOReply();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        ByteArrayOutputStream page = new ByteArrayOutputStream();
        IOOutputStream out = new IOOutputStream(page);
        reply.begin(result, out);
        long length = -1;
        int pages = 0;
        while (true) {
            assertTrue(page.size() <= IOCallback.MAX_DATA_SIZE);
            IOInputStream input = new IOInputStream(new ByteArrayInputStream(page.toByteArray()));
            long remaining = input.readU32();
            for (int value = input.read(); value >= 0; value = input.read()) data.write(value);
            if (pages++ == 0) length = data.size() + remaining;
            assertEquals(length, data.size() + remaining);
            if (remaining == 0) break;
            page.reset();
            reply.next(out);
        }
        assertEquals(3, pages);
        Object[] decoded = IOReply.arguments(new IOInputStream(new ByteArrayInputStream(data.toByteArray())));
        assertEquals(1, decoded.length);
        assertArrayEquals(result, ((List<?>) decoded[0]).toArray());
        page.reset();
        reply.next(out);
        assertArrayEquals(new byte[4], page.toByteArray());
    }

    @Test
    public void malformedMlapiArgumentsFailBeforeDispatch() {
        assertThrows(
            EOFException.class,
            () -> IOReply.arguments(new IOInputStream(new ByteArrayInputStream(new byte[] { 9, 0, 0 }))));
        assertThrows(
            IllegalArgumentException.class,
            () -> IOReply.arguments(new IOInputStream(new ByteArrayInputStream(new byte[] { 6, 1, 1, 0, 0 }))));
        assertThrows(
            IllegalArgumentException.class,
            () -> IOReply.arguments(new IOInputStream(new ByteArrayInputStream(new byte[OCValues.MAX_ARGS + 1]))));
    }

    private static class TrackingValue extends AbstractValue {

        private int released;

        @Override
        public void dispose(Context context) {
            released++;
        }
    }
}
