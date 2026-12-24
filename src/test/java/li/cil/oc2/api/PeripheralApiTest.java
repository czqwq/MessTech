/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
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
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.oredict.OreDictionary;

import org.junit.Test;

import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.ItemDevice;
import li.cil.oc2.api.bus.device.object.Callback;
import li.cil.oc2.api.bus.device.object.Callbacks;
import li.cil.oc2.api.bus.device.object.IOCallbacks;
import li.cil.oc2.api.bus.device.object.ObjectDevice;
import li.cil.oc2.api.bus.device.provider.ItemDeviceProvider;
import li.cil.oc2.api.bus.device.provider.ItemDeviceQuery;
import li.cil.oc2.rpc.ProviderState;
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

    @Test
    public void onlyPublicOc2AnnotationsTriggerAutomaticDiscovery() {
        class Inherited extends StatefulCard {
        }
        assertTrue(Callbacks.hasMethods(Inherited.class));
        assertEquals(
            1,
            Callbacks.collectMethods(new Inherited())
                .size());
        assertFalse(IOCallbacks.hasMethods(Inherited.class));
        Object other = new Object() {

            @li.cil.oc2.rpc.RpcMethod
            public int internal() {
                return 1;
            }

            @li.cil.oc.api.machine.Callback
            public int nativeOC() {
                return 2;
            }

            @Callback
            private int hidden() {
                return 3;
            }
        };
        assertFalse(Callbacks.hasMethods(other));
        assertFalse(IOCallbacks.hasMethods(other.getClass()));
    }

    @Test
    public void cardStateSurvivesRebuildsAndUnloadButPrivateStateDoesNotTravel() {
        Item card = new Item();
        String id = "testoc2:persistent";
        API.registerItemDeviceProvider(id, card, query -> Optional.of(new StatefulCard()));
        ItemStack[] parts = new ItemStack[14];
        parts[10] = new ItemStack(card, 1, 2);
        MachineHost host = host(parts);
        ProviderState state = new ProviderState();
        RpcDevice binding = scan(host, state);
        StatefulCard first = (StatefulCard) binding.externalDevice();
        assertEquals(10, binding.externalSlot());
        first.portable = 9;
        first.secret = 42;
        assertSame(binding, scan(host, state));
        binding.mountVM();
        binding.unmountVM();
        assertEquals(0, first.disposals);
        state.exportCards();
        NBTTagCompound portable = parts[10].getTagCompound()
            .getCompoundTag("oc2:providers")
            .getCompoundTag(id);
        assertEquals(9, portable.getInteger("value"));
        assertFalse(portable.hasKey("private"));
        NBTTagCompound saved = new NBTTagCompound();
        state.write(saved, host.hardware());
        state.unload();
        assertEquals(1, first.disposals);
        assertFalse(binding.canAccess());
        StatefulCard resumed = (StatefulCard) scan(host, state).externalDevice();
        assertNotSame(first, resumed);
        assertEquals(42, resumed.secret);
        assertEquals(9, resumed.portable);
        state.clear();

        parts[10] = parts[10].copy();
        state.read(saved, host.hardware());
        StatefulCard reloaded = (StatefulCard) scan(host, state).externalDevice();
        assertEquals(42, reloaded.secret);
        assertEquals(9, reloaded.portable);
        parts[10] = parts[10].copy();
        state.exportCards();
        StatefulCard moved = (StatefulCard) scan(host, state).externalDevice();
        assertEquals(0, moved.secret);
        assertEquals(9, moved.portable);
        assertEquals(1, reloaded.disposals);
        moved.portable = 0;
        state.exportCards();
        assertFalse(parts[10].hasTagCompound());
        state.clear();
    }

    @Test
    public void metadataAndPhysicalStackArePartOfTheLiveBindingEvenForWildcardProviders() {
        Item card = new Item();
        API.registerItemDeviceProvider(
            "testoc2:metadata",
            card,
            OreDictionary.WILDCARD_VALUE,
            false,
            query -> Optional.of(new StatefulCard()));
        ItemStack[] parts = new ItemStack[14];
        parts[10] = new ItemStack(card, 1, 0);
        MachineHost host = host(parts);
        ProviderState state = new ProviderState();
        RpcDevice first = scan(host, state);
        first.mountVM();
        parts[10].setItemDamage(1);
        assertFalse(first.isPresent());
        RpcDevice second = scan(host, state);
        assertNotSame(first.externalDevice(), second.externalDevice());
        assertEquals(first.id(), second.id());
        StatefulCard removed = (StatefulCard) first.externalDevice();
        assertEquals(0, removed.disposals);
        first.unmountVM();
        assertEquals(1, removed.disposals);
        parts[10] = new ItemStack(new Item());
        state.begin();
        List<RpcDevice> devices = new ArrayList<>();
        assertEquals(0, API.addItemDevices(host, devices, state));
        state.finish();
        assertTrue(devices.isEmpty());
        assertFalse(second.canAccess());
        assertEquals(1, ((StatefulCard) second.externalDevice()).disposals);
    }

    private static RpcDevice scan(MachineHost host, ProviderState state) {
        state.begin();
        List<RpcDevice> devices = new ArrayList<>();
        API.addItemDevices(host, devices, state);
        state.finish();
        assertEquals(1, devices.size());
        return devices.get(0);
    }

    private static class StatefulCard implements ItemDevice {

        int portable;
        int secret;
        int disposals;

        @Callback
        public int value() {
            return portable;
        }

        @Override
        public void dispose() {
            disposals++;
        }

        @Override
        public NBTTagCompound serializeNBT() {
            NBTTagCompound state = new NBTTagCompound();
            state.setInteger("private", secret);
            return state;
        }

        @Override
        public void deserializeNBT(NBTTagCompound tag) {
            secret = tag.getInteger("private");
        }

        @Override
        public void importFromItemStack(NBTTagCompound tag) {
            portable = tag.getInteger("value");
        }

        @Override
        public void exportToItemStack(NBTTagCompound tag) {
            if (portable != 0) tag.setInteger("value", portable);
        }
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
