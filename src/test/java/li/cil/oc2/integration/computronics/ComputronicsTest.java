/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.computronics;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc.api.machine.Arguments;
import li.cil.oc.api.network.Connector;
import li.cil.oc.server.machine.ArgumentsImpl;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import scala.collection.mutable.WrappedArray;

/** Uses the real OC argument parser. The host RF store and OC network connector are in-memory fixtures. */
public class ComputronicsTest {

    private static Arguments arguments(String type, String method, Object... args) {
        ComputronicsCalls.prepare(type, method, args);
        return new ArgumentsImpl(WrappedArray.make(args));
    }

    @Test
    public void restrictsMountedCardsToSupportedMetadata() {
        assertEquals("particle", ComputronicsCards.component(3));
        assertEquals("beep", ComputronicsCards.component(5));
        assertEquals("noise", ComputronicsCards.component(8));
        assertEquals("sound", ComputronicsCards.component(9));
        for (int meta : new int[] { -1, 0, 1, 2, 4, 6, 7, 10, 11, 12, 13, 14, 15, Short.MAX_VALUE }) {
            assertEquals("", ComputronicsCards.component(meta));
        }
        assertFalse(ComputronicsCards.accepts(null));
    }

    @Test
    public void tapeAcceptsBinaryTextAndSingleBytes() {
        byte[] raw = { 0, 13, 10, (byte) 0xFF };
        assertSame(raw, arguments("tape_drive", "write", raw).checkByteArray(0));
        String text = "声音\0\n";
        assertArrayEquals(
            text.getBytes(StandardCharsets.UTF_8),
            arguments("tape_drive", "write", text).checkByteArray(0));
        assertEquals(255, arguments("tape_drive", "write", 255).checkInteger(0));
        assertEquals(0, arguments("tape_drive", "read").count());
        assertEquals(-8_192, arguments("tape_drive", "seek", -8_192).checkInteger(0));
    }

    @Test
    public void boundsTapeAllocationBeforeCallingTheDriver() {
        int max = ComputronicsCalls.MAX_TAPE_READ;
        assertEquals(max, arguments("tape_drive", "read", max).checkInteger(0));
        for (Number n : new Number[] { max + 1, Long.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY }) {
            assertThrows(IllegalArgumentException.class, () -> arguments("tape_drive", "read", n));
        }
        assertEquals(max + 1, arguments("filesystem", "read", max + 1).checkInteger(0));
    }

    @Test
    public void beepRestoresFractionalAndIntegralFrequenciesAsNumbers() {
        Map<Object, Object> input = new LinkedHashMap<>();
        input.put("261.63", 0.25);
        input.put(440, 0.5);
        Map<?, ?> notes = arguments("beep", "beep", input).checkTable(0);
        assertEquals(0.25, notes.get(261.63));
        assertEquals(0.5, notes.get(440D));
        input.put("440.0", 0.9);
        assertThrows(IllegalArgumentException.class, () -> arguments("beep", "beep", input));
        for (String invalid : new String[] { "abc", "NaN", "1e1000" }) {
            assertThrows(IllegalArgumentException.class, () -> arguments("beep", "beep", Map.of(invalid, 1)));
        }
    }

    @Test
    public void preventsNegativeRadarEnergyCostWithoutChangingTheDefaultRadius() {
        for (String method : new String[] { "getPlayers", "getItems", "getEntities", "getMobs" }) {
            assertEquals(0, arguments("radar", method).count());
            assertEquals(3, arguments("radar", method, 3).checkInteger(0));
            assertThrows(IllegalArgumentException.class, () -> arguments("radar", method, -50));
            assertThrows(IllegalArgumentException.class, () -> arguments("radar", method, 0));
        }
    }

    @Test
    public void onlyEnergyConsumingNativeMethodsCanUseCasePower() {
        assertTrue(CardPower.consumes("particle", "spawn"));
        assertTrue(CardPower.consumes("beep", "beep"));
        assertTrue(CardPower.consumes("noise", "play"));
        assertTrue(CardPower.consumes("noise", "process"));
        assertTrue(CardPower.consumes("sound", "process"));
        assertFalse(CardPower.consumes("sound", "open"));
        assertFalse(CardPower.consumes("sound", "modes"));
        assertFalse(CardPower.consumes("tape_drive", "play"));
        assertEquals(0, CardPower.capacity(10, Double.POSITIVE_INFINITY), 0);
        assertEquals(0, CardPower.capacity(0, 0.1), 0);
        assertEquals(CardPower.MAX_RF * 0.1, CardPower.capacity(Integer.MAX_VALUE, 0.1), 0);
    }

    @Test
    public void onlyActualShortfallIsBilledAndFractionalRfIsRetained() throws Exception {
        Power store = new Power();
        store.buffer = 3;
        assertTrue(CardPower.call(store.host, store.connector, 0.5, () -> store.spend(2)));
        assertEquals(20, store.rf);
        assertEquals(1, store.buffer, 0);
        assertTrue(CardPower.call(store.host, store.connector, 0.5, () -> store.spend(2.25)));
        assertEquals(17, store.rf);
        assertEquals(0.25, store.buffer, 0);
        assertTrue(CardPower.call(store.host, store.connector, 0.5, () -> store.spend(0.25)));
        assertEquals(17, store.rf);
        assertEquals(0, store.buffer, 0);
    }

    @Test
    public void failedAndThrowingCallbacksDoNotLeaveEnergyOnTheNetwork() throws Exception {
        Power store = new Power();
        assertFalse(CardPower.call(store.host, store.connector, 0.5, () -> store.spend(50)));
        assertEquals(20, store.rf);
        assertEquals(0, store.buffer, 0);
        assertThrows(
            IllegalArgumentException.class,
            () -> CardPower
                .call(store.host, store.connector, 0.5, () -> { throw new IllegalArgumentException("Invalid note"); }));
        assertEquals(20, store.rf);
        assertEquals(0, store.buffer, 0);
        assertThrows(IllegalStateException.class, () -> CardPower.call(store.host, store.connector, 0.5, () -> {
            assertTrue(store.spend(1.5));
            throw new IllegalStateException("Driver failed after charging");
        }));
        assertEquals(17, store.rf);
        assertEquals(0, store.buffer, 0);
    }

    @Test
    public void noSupplyAndInvalidExchangeRatesCannotCreatePower() throws Exception {
        Power store = new Power();
        for (double rate : new double[] { 0, -1, Double.NaN, Double.POSITIVE_INFINITY }) {
            assertFalse(CardPower.call(store.host, store.connector, rate, () -> store.spend(1)));
        }
        assertEquals(20, store.rf);
        store.rf = 0;
        assertFalse(CardPower.call(store.host, store.connector, 0.5, () -> store.spend(1)));
        assertEquals(0, store.buffer, 0);
    }

    @Test
    public void oversizedQueuesAreDroppedBeforeTheIdentityOrOtherItemData() {
        ItemStack stack = new ItemStack(new Item());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("ownerTag", "unchanged");
        stack.setTagCompound(tag);
        NBTTagCompound data = new NBTTagCompound();
        NBTTagCompound node = new NBTTagCompound();
        node.setString("address", "same-node");
        data.setTag("node", node);
        data.setByte("volume", (byte) 42);
        byte[] queue = new byte[Short.MAX_VALUE * 2];
        new Random(123).nextBytes(queue);
        data.setByteArray("bbuffer", queue);
        ComputronicsRack.saveData(stack, data);
        assertTrue(Content.fitsPacket(stack));
        assertEquals("unchanged", tag.getString("ownerTag"));
        assertEquals(
            "same-node",
            tag.getCompoundTag("oc:data")
                .getCompoundTag("node")
                .getString("address"));
        assertEquals(
            42,
            tag.getCompoundTag("oc:data")
                .getByte("volume"));
        assertFalse(
            tag.getCompoundTag("oc:data")
                .hasKey("bbuffer"));
        NBTTagCompound small = new NBTTagCompound();
        small.setByteArray("nbuffer", new byte[] { 1, 2, 3 });
        ComputronicsRack.saveData(stack, small);
        assertArrayEquals(
            new byte[] { 1, 2, 3 },
            tag.getCompoundTag("oc:data")
                .getByteArray("nbuffer"));
    }

    private static final class Power {

        private int rf = 20;
        private double buffer;

        private final MachineHost host = (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "energy" -> rf;
            case "consumeEnergy" -> {
            int amount = (int) args[0];
            assertTrue(amount > 0 && amount <= rf);
            if (!(boolean) args[1]) rf -= amount;
            yield true;
            }
            case "receiveEnergy" -> {
            int amount = (int) args[0];
            assertTrue(amount > 0 && amount + rf <= 20);
            if (!(boolean) args[1]) rf += amount;
            yield amount;
            }
            default -> throw new AssertionError(method);
            });

        private final Connector connector = (Connector) Proxy.newProxyInstance(
            Connector.class.getClassLoader(),
            new Class<?>[] { Connector.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "localBuffer" -> buffer;
            case "localBufferSize" -> 10D;
            case "changeBuffer" -> {
            double requested = buffer + (double) args[0];
            buffer = Math.min(10, Math.max(0, requested));
            yield requested - buffer;
            }
            default -> throw new AssertionError(method);
            });

        private boolean spend(double amount) {
            if (buffer < amount) return false;
            buffer -= amount;
            return true;
        }
    }
}
