package com.refinedmods.refinedstorage.legacy.integration.ae2;

import static appeng.api.config.Actionable.MODULATE;
import static appeng.api.config.Actionable.SIMULATE;
import static com.refinedmods.refinedstorage.api.core.Action.EXECUTE;
import static com.refinedmods.refinedstorage.legacy.network.NetworkGraphTest.poweredNetwork;
import static org.junit.Assert.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import com.mojang.authlib.GameProfile;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorageImpl;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSItem;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;

import appeng.api.config.AccessRestriction;
import appeng.api.config.StorageFilter;
import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IBaseMonitor;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.IStorageBusMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;
import appeng.me.storage.StorageBusInventoryHandler;

public class ExposerMonitorTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final IAEStackType<IAEItemStack> ITEMS = channel();
    private static final IPlayerRegistry PLAYERS = proxy(IPlayerRegistry.class, (self, method, args) -> {
        assertEquals("getID", method.getName());
        return OWNER.equals(((GameProfile) args[0]).getId()) ? 5 : -1;
    });
    private static final Exposer HANDLER = new Exposer(
        ITEMS,
        PLAYERS,
        ExposerMonitorTest::key,
        stack -> item(stack, 1));

    private final RSNode node = new RSNode("exposer");
    private final RootStorage root = poweredNetwork(node).storage();
    private final IGrid grid = grid();
    private final ExposerMonitor monitor = bus(node, grid);
    private final ItemStack sample = new ItemStack(new Item().setHasSubtypes(true), 1, 21).setStackDisplayName("A");
    private final RSKey key = key(sample);

    @Test
    public void onlyTheExposerAdvertisesItemsAndCanBeAttachedWhileOffline() {
        IAEStackType<?> fluids = channel();
        node.active = false;
        assertEquals(0, node.getSizeInventory());
        assertEquals(6, RSEnergy.usage(node));
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            assertTrue(HANDLER.canHandle(node, side, ITEMS, null));
            assertTrue(HANDLER.getInventory(node, side, ITEMS, null) instanceof IStorageBusMonitor);
            assertFalse(HANDLER.canHandle(node, side, fluids, null));
            assertNull(HANDLER.getInventory(node, side, fluids, null));
            assertFalse(HANDLER.canHandle(new RSNode("disk_drive"), side, ITEMS, null));
        }
        assertSame(ITEMS, monitor.getStackType());
        assertFalse(
            monitor.getStorageList()
                .iterator()
                .hasNext());
    }

    @Test
    public void simulationAndPartialResultsPreserveLongQuantitiesTagsAndRequestStacks() {
        long limit = (long) Integer.MAX_VALUE + 41;
        root.addSource(new LimitedStorageImpl(limit));
        IAEItemStack request = item(sample, limit + 9);
        assertTrue(monitor.canAccept(request));
        assertEquals(
            9,
            monitor.injectItems(request, SIMULATE, null)
                .getStackSize());
        assertEquals(0, root.get(key));
        assertEquals(
            9,
            monitor.injectItems(request, MODULATE, null)
                .getStackSize());
        assertEquals(limit + 9, request.getStackSize());
        assertEquals(limit, root.get(key));
        assertFalse(monitor.canAccept(request));
        assertSame(request, monitor.injectItems(request, MODULATE, null));
        assertEquals(
            limit,
            monitor.getAvailableItem(request, 1)
                .getStackSize());
        assertNull(
            monitor.extractItems(
                item(
                    sample.copy()
                        .setStackDisplayName("B"),
                    1),
                MODULATE,
                null));
        assertEquals(
            limit,
            monitor.extractItems(request, SIMULATE, null)
                .getStackSize());
        assertEquals(limit, root.get(key));
        IAEItemStack extracted = monitor.extractItems(request, MODULATE, null);
        assertEquals(limit, extracted.getStackSize());
        assertTrue(key.sameItem(extracted.getItemStack()));
        assertEquals(0, root.get(key));
        assertNull(monitor.extractItems(request, MODULATE, null));
        assertNull(monitor.injectItems(item(sample, 2), MODULATE, null));
        assertEquals(2, root.get(key));
        assertNull(monitor.extractItems(item(sample, 0), MODULATE, null));
        assertNull(monitor.injectItems(null, MODULATE, null));
    }

    @Test
    public void itemScanFiltersOutFluidsAndHonorsBothTheBusPredicateAndExtractability()
        throws ReflectiveOperationException {
        StorageImpl writeOnly = new StorageImpl() {

            @Override
            public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
                return 0;
            }
        };
        writeOnly.insert(key, 17, EXECUTE, Actor.EMPTY);
        root.addSource(writeOnly);
        root.addSource(new StorageImpl());
        // Forge's FluidRegistry initializer dereferences Blocks.water before headless tests have vanilla blocks.
        var constructor = RSKey.class.getDeclaredConstructor(String.class, Item.class, int.class, NBTTagCompound.class);
        constructor.setAccessible(true);
        RSKey water = constructor.newInstance("water", null, 0, null);
        assertTrue(water.isFluid());
        root.insert(water, 5000, EXECUTE, Actor.EMPTY);
        assertNull(monitor.getAvailableItem(item(sample, 1), 0));
        monitor.setMode(StorageFilter.NONE);
        assertEquals(
            17,
            monitor.getAvailableItem(item(sample, 1), 1)
                .getStackSize());
        List<IAEItemStack> entries = new ArrayList<>();
        IItemList<IAEItemStack> out = output(entries);
        assertSame(out, monitor.getAvailableItems(out, 2, Optional.of(stack -> false)));
        assertTrue(entries.isEmpty());
        monitor.getAvailableItems(out, 3);
        assertEquals(1, entries.size());
        assertTrue(
            key.sameItem(
                entries.get(0)
                    .getItemStack()));
        assertNull(monitor.extractItems(item(sample, 30), MODULATE, null));
        assertEquals(5000, root.get(water));
    }

    @Test
    public void externalChangesAreCoalescedAndPowerLossRemovesStaleItems() {
        StorageImpl disk = new StorageImpl();
        root.addSource(disk);
        Changes listener = new Changes();
        monitor.addListener(listener, listener);
        assertEquals(TickRateModulation.SLOWER, monitor.onTick());
        root.insert(key, 11, EXECUTE, Actor.EMPTY);
        root.extract(key, 4, EXECUTE, Actor.EMPTY);
        assertEquals(
            7,
            monitor.getAvailableItem(item(sample, 1), 1)
                .getStackSize());
        assertEquals(TickRateModulation.URGENT, monitor.onTick());
        monitor.onTick();
        assertEquals(List.of(7L), listener.deltas);
        monitor.extractItems(item(sample, 3), MODULATE, null);
        monitor.onTick();
        assertEquals(List.of(7L, -3L), listener.deltas);
        node.active = false;
        monitor.onTick();
        assertFalse(monitor.canAccept(item(sample, 1)));
        assertNull(monitor.getAvailableItem(item(sample, 1), 2));
        node.active = true;
        monitor.onTick();
        root.removeSource(disk);
        monitor.onTick();
        assertEquals(List.of(7L, -3L, -4L, 4L, -4L), listener.deltas);
        assertEquals(4, disk.getStored());
        monitor.removeListener(listener);
        root.addSource(disk);
        monitor.onTick();
        assertEquals(5, listener.deltas.size());
    }

    @Test
    public void aTransferDoesNotSwallowPendingChangesToOtherItemVariants() {
        root.addSource(new StorageImpl());
        Changes listener = new Changes();
        monitor.addListener(listener, listener);
        monitor.onTick();
        root.insert(key, 6, EXECUTE, Actor.EMPTY);
        ItemStack tagged = sample.copy()
            .setStackDisplayName("B");
        assertNull(monitor.injectItems(item(tagged, 3), MODULATE, null));
        assertEquals(List.of(3L), listener.deltas);
        monitor.onTick();
        assertEquals(List.of(3L, 6L), listener.deltas);
        assertEquals(6, root.get(key));
        assertEquals(3, root.get(key(tagged)));
    }

    @Test
    public void sameItemChangesSurviveNestedTransfersAndNegativeWatcherQueries() {
        root.addSource(new StorageImpl());
        Changes listener = new Changes();
        monitor.addListener(listener, listener);
        monitor.onTick();
        root.insert(key, 9, EXECUTE, Actor.EMPTY);
        assertEquals(
            3,
            monitor.extractItems(item(sample, 3), MODULATE, null)
                .getStackSize());
        assertEquals(List.of(-3L), listener.deltas);
        IAEItemStack change = item(sample, -3);
        assertEquals(
            6,
            monitor.getAvailableItem(change, 2)
                .getStackSize());
        assertEquals(-3, change.getStackSize());
        monitor.onTick();
        assertEquals(List.of(-3L, 9L), listener.deltas);
        root.extract(key, 6, EXECUTE, Actor.EMPTY);
        assertNull(monitor.injectItems(item(sample, 6), MODULATE, null));
        monitor.onTick();
        assertEquals(List.of(-3L, 9L, 6L, -6L), listener.deltas);
        assertEquals(6, root.get(key));
    }

    @Test
    public void actualAeStorageBusHandlersCanSplitReadAndWriteAndReplaceAnInvalidToken() {
        root.addSource(new StorageImpl());
        IAEItemStack request = item(sample, 7);
        ExposerMonitor writer = bus(node, grid);
        var input = new StorageBusInventoryHandler<>(writer, ITEMS, () -> AccessRestriction.READ_WRITE);
        input.setBaseAccess(AccessRestriction.WRITE);
        Changes inputListener = new Changes();
        inputListener.token = input;
        writer.addListener(inputListener, input);
        var output = new StorageBusInventoryHandler<>(monitor, ITEMS, () -> AccessRestriction.READ_WRITE);
        output.setBaseAccess(AccessRestriction.READ);
        Changes outputListener = new Changes();
        outputListener.token = output;
        monitor.addListener(outputListener, output);
        assertSame(request, output.injectItems(request, MODULATE, null));
        assertNull(input.injectItems(request, MODULATE, null));
        assertNull(input.extractItems(request, MODULATE, null));
        assertNull(writer.getAvailableItem(request, 1));
        List<IAEItemStack> entries = new ArrayList<>();
        output.getAvailableItems(output(entries), 2);
        assertEquals(1, entries.size());
        assertEquals(
            7,
            entries.get(0)
                .getStackSize());
        ExposerMonitor replacement = bus(node, grid);
        assertNull(replacement.getAvailableItem(request, 3));
        outputListener.token = null;
        assertEquals(
            7,
            replacement.extractItems(request, MODULATE, null)
                .getStackSize());
        assertEquals(0, root.get(key));
    }

    @Test
    public void securedNetworksUseTheBusPlacerOrTheActiveMeSecurityOwner() {
        RSNode manager = new RSNode("security_manager");
        manager.owner = node.owner = OWNER;
        node.ownerName = "owner";
        manager.setInventorySlotContents(manager.slots() - 1, new ItemStack(new RSItem("fallback_security_card")));
        RootStorage guarded = poweredNetwork(node, manager).storage();
        guarded.addSource(new StorageImpl());
        int[] securityOwner = { -1 };
        ISecurityGrid security = proxy(ISecurityGrid.class, (self, method, args) -> switch (method.getName()) {
            case "isAvailable" -> securityOwner[0] >= 0;
            case "getOwner" -> securityOwner[0];
            default -> throw new AssertionError(method);
        });
        ExposerMonitor connected = bus(node, grid(security));
        IAEItemStack request = item(sample, 2);
        assertNull(connected.injectItems(request, MODULATE, null));
        securityOwner[0] = 9;
        assertNull(connected.getAvailableItem(request, 1));
        assertNull(connected.extractItems(request, MODULATE, null));
        assertSame(request, connected.injectItems(request, MODULATE, null));
        securityOwner[0] = 5;
        assertEquals(
            2,
            connected.getAvailableItem(request, 2)
                .getStackSize());
        assertEquals(
            2,
            connected.extractItems(request, MODULATE, null)
                .getStackSize());
        manager.setInventorySlotContents(manager.slots() - 1, null);
        assertSame(request, connected.injectItems(request, MODULATE, null));
        assertEquals(0, guarded.get(key));
    }

    @Test
    public void cachedBusCannotBypassAccessModeRedstoneSecurityOrReassignment() {
        root.addSource(new StorageImpl());
        IAEItemStack request = item(sample, 2);
        node.config.setInteger("access", 1);
        assertNull(monitor.injectItems(request, MODULATE, null));
        assertNull(monitor.getAvailableItem(request, 1));
        assertNull(monitor.extractItems(request, SIMULATE, null));
        node.config.setInteger("access", 2);
        assertSame(request, monitor.injectItems(request, MODULATE, null));
        assertEquals(
            2,
            monitor.extractItems(request, SIMULATE, null)
                .getStackSize());
        node.redstone = 1;
        assertNull(monitor.getAvailableItem(request, 2));
        assertNull(monitor.extractItems(request, MODULATE, null));
        node.redstone = 0;
        node.config.setInteger("access", 0);
        RSNode manager = new RSNode("security_manager");
        manager.owner = node.owner = UUID.randomUUID();
        RootStorage guarded = poweredNetwork(node, manager).storage();
        guarded.addSource(new StorageImpl());
        guarded.insert(key, 18, EXECUTE, Actor.EMPTY);
        assertNull(monitor.getAvailableItem(request, 3));
        assertNull(monitor.extractItems(request, MODULATE, null));
        assertSame(request, monitor.injectItems(request, MODULATE, null));
        assertEquals(18, guarded.get(key));
        RootStorage replacement = poweredNetwork(node).storage();
        replacement.addSource(new StorageImpl());
        replacement.insert(key, 9, EXECUTE, Actor.EMPTY);
        assertEquals(
            9,
            monitor.getAvailableItem(request, 4)
                .getStackSize());
        assertEquals(2, root.get(key));
        node.invalidate();
        assertNull(monitor.extractItems(request, MODULATE, null));
        assertEquals(9, replacement.get(key));
    }

    @Test
    public void duplicateBusesCannotCountOrSimulateTheSameItemsTwiceAndCanTakeOver() {
        RSNode second = new RSNode("exposer");
        ExposerMonitor duplicate = bus(second, grid);
        ExposerMonitor separate = bus(second, grid());
        RootStorage shared = poweredNetwork(node, second).storage();
        shared.addSource(new LimitedStorageImpl(13));
        IAEItemStack request = item(sample, 20);
        assertEquals(
            7,
            monitor.injectItems(request, SIMULATE, null)
                .getStackSize());
        assertSame(request, duplicate.injectItems(request, SIMULATE, null));
        monitor.injectItems(request, MODULATE, null);
        assertEquals(
            13,
            monitor.getAvailableItem(request, 1)
                .getStackSize());
        assertNull(duplicate.getAvailableItem(request, 1));
        assertNull(duplicate.extractItems(request, SIMULATE, null));
        assertEquals(
            13,
            separate.getAvailableItem(request, 1)
                .getStackSize());
        node.active = false;
        assertEquals(
            13,
            duplicate.getAvailableItem(request, 2)
                .getStackSize());
        assertEquals(
            13,
            duplicate.extractItems(request, MODULATE, null)
                .getStackSize());
        assertNull(separate.getAvailableItem(request, 3));
        node.active = true;
        assertNull(monitor.getAvailableItem(request, 4));
        second.active = false;
        assertNull(monitor.getAvailableItem(request, 5));
    }

    @Test
    public void synchronousExternalStorageCallbackCannotReenterTheSameRoot() {
        IAEItemStack request = item(sample, 1);
        root.addSource(new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                assertSame(request, monitor.injectItems(request, MODULATE, null));
                return super.insert(resource, amount, action, actor);
            }
        });
        assertNull(monitor.injectItems(request, MODULATE, null));
        assertEquals(1, root.get(key));
        assertEquals(
            1,
            monitor.extractItems(request, MODULATE, null)
                .getStackSize());
    }

    // The global AE stack types bootstrap FML. Substitute the registries and host for plain JUnit.
    @SuppressWarnings("unchecked")
    private static IAEStackType<IAEItemStack> channel() {
        return proxy(IAEStackType.class, (self, method, args) -> {
            assertEquals("createList", method.getName());
            return output(new ArrayList<>());
        });
    }

    private static ExposerMonitor bus(RSNode node, IGrid grid) {
        IGridNode connection = proxy(IGridNode.class, (self, method, args) -> switch (method.getName()) {
            case "getGrid" -> grid;
            case "isActive" -> true;
            case "getPlayerID" -> 5;
            default -> throw new AssertionError(method);
        });
        IActionHost host = proxy(IActionHost.class, (self, method, args) -> {
            assertEquals("getActionableNode", method.getName());
            return connection;
        });
        return (ExposerMonitor) HANDLER.getInventory(node, ForgeDirection.NORTH, ITEMS, new MachineSource(host));
    }

    private static IGrid grid() {
        return grid(null);
    }

    private static IGrid grid(ISecurityGrid security) {
        return proxy(IGrid.class, (self, method, args) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(self);
            case "equals" -> self == args[0];
            case "getCache" -> security;
            default -> throw new AssertionError(method);
        });
    }

    private static RSKey key(ItemStack stack) {
        return RSKeyTest.sampleItem("example:part", stack);
    }

    private static IAEItemStack item(ItemStack stack, long count) {
        long[] size = { count };
        return proxy(IAEItemStack.class, (self, method, args) -> switch (method.getName()) {
            case "getItemStack" -> {
                ItemStack copy = stack.copy();
                copy.stackSize = (int) Math.min(Integer.MAX_VALUE, size[0]);
                yield copy;
            }
            case "getStackSize" -> size[0];
            case "copy" -> item(stack.copy(), size[0]);
            case "setStackSize" -> {
                size[0] = (long) args[0];
                yield self;
            }
            default -> throw new AssertionError(method);
        });
    }

    @SuppressWarnings("unchecked")
    private static IItemList<IAEItemStack> output(List<IAEItemStack> entries) {
        return proxy(IItemList.class, (self, method, args) -> {
            if (method.getName()
                .equals("iterator")) return entries.iterator();
            assertEquals("add", method.getName());
            entries.add((IAEItemStack) args[0]);
            return null;
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }

    private static final class Changes implements IMEMonitorHandlerReceiver<IAEItemStack> {

        final List<Long> deltas = new ArrayList<>();
        Object token = this;

        @Override
        public boolean isValid(Object token) {
            return token == this.token;
        }

        @Override
        public void postChange(IBaseMonitor<IAEItemStack> inventory, Iterable<IAEItemStack> changes,
            BaseActionSource source) {
            for (IAEItemStack stack : changes) deltas.add(stack.getStackSize());
        }

        @Override
        public void onListUpdate() {}
    }
}
