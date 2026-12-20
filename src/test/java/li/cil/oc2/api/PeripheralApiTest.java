/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.ItemDevice;
import li.cil.oc2.api.bus.device.object.Callback;
import li.cil.oc2.api.bus.device.object.ObjectDevice;
import li.cil.oc2.api.bus.device.provider.ItemDeviceProvider;
import li.cil.oc2.api.bus.device.provider.ItemDeviceQuery;
import li.cil.oc2.rpc.RpcDevice;

public class PeripheralApiTest {

    private static final UUID MACHINE = new UUID(0, 7);

    @Test
    public void registryRejectsDuplicateAndInvalidNamesAndUsesStableProviderIds() {
        String id = "testoc2:peripheral/heat";
        API.registerBlockDeviceProvider(id, query -> Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> API.registerBlockDeviceProvider(id, q -> Optional.empty()));
        assertThrows(
            IllegalArgumentException.class,
            () -> API.registerBlockDeviceProvider("unqualified", q -> Optional.empty()));
        UUID first = API.deviceId(MACHINE, "block", id);
        assertEquals(first, API.deviceId(MACHINE, "block", id));
        assertNotEquals(first, API.deviceId(MACHINE, "block", "testoc2:other"));
        assertNotEquals(first, API.deviceId(MACHINE, "slot/10", id));
        assertNotEquals(first, API.deviceId(new UUID(0, 8), "block", id));
    }

    @Test
    public void cardSlotsUseMetadataWithoutCreatingADeviceOnClientAndChargeOnlyPresentDevices() {
        Item card = new Item();
        ItemStack[] parts = new ItemStack[14];
        parts[10] = new ItemStack(card, 1, 2);
        parts[11] = new ItemStack(card, 1, 2);
        parts[12] = new ItemStack(card, 1, 3);
        AtomicInteger created = new AtomicInteger();
        API.registerItemDeviceProvider("testoc2:temperature", card, 2, false, new ItemDeviceProvider() {

            @Override
            public Optional<ItemDevice> getDevice(ItemDeviceQuery query) {
                created.incrementAndGet();
                assertSame(parts[query.getSlot()], query.getItemStack());
                return Optional.of(new ObjectDevice(new TemperatureProbeDevice()));
            }

            @Override
            public int getEnergyConsumption(ItemDeviceQuery query) {
                return 3;
            }
        });
        API.registerItemDeviceProvider("testoc2:module", card, 3, true, query -> Optional.empty());
        assertTrue(API.accepts(false, parts[10]));
        assertFalse(API.accepts(true, parts[10]));
        assertFalse(API.accepts(false, parts[12]));
        assertTrue(API.accepts(true, parts[12]));
        assertEquals(0, created.get());
        MachineHost host = host(parts);
        List<RpcDevice> first = new ArrayList<>();
        assertEquals(6, API.addItemDevices(host, first));
        assertEquals(2, created.get());
        assertEquals(
            "temperature_probe",
            first.get(0)
                .type());
        assertNotEquals(
            first.get(0)
                .id(),
            first.get(1)
                .id());
        parts[10] = null;
        List<RpcDevice> second = new ArrayList<>();
        assertEquals(3, API.addItemDevices(host, second));
        assertEquals(
            first.get(1)
                .id(),
            second.get(0)
                .id());
    }

    private static MachineHost host(ItemStack[] parts) {
        IInventory inventory = (IInventory) Proxy.newProxyInstance(
            IInventory.class.getClassLoader(),
            new Class<?>[] { IInventory.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "getSizeInventory" -> parts.length;
            case "getStackInSlot" -> parts[(int) args[0]];
            default -> throw new AssertionError(method);
            });
        return (MachineHost) Proxy.newProxyInstance(
            MachineHost.class.getClassLoader(),
            new Class<?>[] { MachineHost.class },
            (proxy, method, args) -> switch (method.getName()) {
            case "machineId" -> MACHINE;
            case "robot" -> false;
            case "hardware" -> inventory;
            default -> throw new AssertionError(method);
            });
    }

    private static final class TemperatureProbeDevice {

        @Callback
        public int temperature() {
            return 25;
        }
    }
}
