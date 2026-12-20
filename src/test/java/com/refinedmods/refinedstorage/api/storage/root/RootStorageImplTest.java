package com.refinedmods.refinedstorage.api.storage.root;

import static com.refinedmods.refinedstorage.api.core.Action.EXECUTE;
import static com.refinedmods.refinedstorage.api.core.Action.SIMULATE;
import static com.refinedmods.refinedstorage.api.storage.Actor.EMPTY;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceListImpl;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.TransferHelper;
import com.refinedmods.refinedstorage.api.storage.composite.CompositeStorageImpl;
import com.refinedmods.refinedstorage.api.storage.composite.PriorityProvider;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorage;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorageProvider;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorageImpl;

/** JUnit 4 versions of upstream root, composite, external and transfer storage scenarios. */
public class RootStorageImplTest {

    private static final ResourceKey IRON = new ResourceKey() {};
    private final RootStorage root = new RootStorageImpl();

    @Test
    public void limitsCapacityAndHonorsIndependentInsertAndExtractPriorities() {
        PrioritizedDisk primary = new PrioritizedDisk(100, 10, 0);
        PrioritizedDisk secondary = new PrioritizedDisk(50, 0, 10);
        root.addSource(secondary);
        root.addSource(primary);
        List<Long> changes = new ArrayList<>();
        root.addListener(change -> changes.add(change.change()));

        assertEquals(150L, root.insert(IRON, 160, SIMULATE, EMPTY));
        assertEquals(0L, root.getStored());
        assertTrue(changes.isEmpty());
        assertEquals(95L, root.insert(IRON, 95, EXECUTE, EMPTY));
        assertEquals(95L, primary.getStored());
        assertEquals(0L, secondary.getStored());
        assertEquals(55L, root.insert(IRON, 65, EXECUTE, EMPTY));
        assertEquals(100L, primary.getStored());
        assertEquals(50L, secondary.getStored());
        assertEquals(55L, root.extract(IRON, 55, SIMULATE, EMPTY));
        assertEquals(150L, root.get(IRON));
        assertEquals(55L, root.extract(IRON, 55, EXECUTE, EMPTY));
        assertEquals(95L, primary.getStored());
        assertEquals(0L, secondary.getStored());

        root.removeSource(primary);
        assertFalse(root.contains(IRON));
        assertEquals(Arrays.asList(95L, 55L, -55L, -95L), changes);
        root.addSource(primary);
        assertEquals(95L, root.get(IRON));
    }

    @Test
    public void onlyExecutesInterceptorsOnRealInsertAndRejectsImpossibleClaims() {
        root.addSource(new StorageImpl());
        List<Long> received = new ArrayList<>();
        root.addListener(new RootStorageListener() {

            @Override
            public long beforeInsert(ResourceKey resource, long amount) {
                received.add(amount);
                return 3;
            }

            @Override
            public long afterInsert(ResourceKey resource, long amount) {
                received.add(amount);
                return 0;
            }

            @Override
            public void changed(MutableResourceList.OperationResult change) {
                assertEquals(7L, change.change());
            }
        });
        assertEquals(10L, root.insert(IRON, 10, SIMULATE, EMPTY));
        assertTrue(received.isEmpty());
        assertEquals(10L, root.insert(IRON, 10, EXECUTE, EMPTY));
        assertEquals(Arrays.asList(10L, 7L), received);
        assertEquals(7L, root.get(IRON));
        assertThrows(IllegalStateException.class, () -> root.insert(IRON, 2, EXECUTE, EMPTY));
        assertEquals(7L, root.get(IRON));
    }

    @Test
    public void detectsExternalInventoryDeltasExactlyOnceAndStopsAfterDetach() {
        ExternalInventory inventory = new ExternalInventory();
        ExternalStorage external = new ExternalStorage(inventory, (resource, actor) -> {});
        root.addSource(external);
        long amount = (long) Integer.MAX_VALUE + 1;
        inventory.insert(IRON, amount, EXECUTE, EMPTY);
        assertTrue(external.detectChanges());
        assertFalse(external.detectChanges());
        assertEquals(amount, root.get(IRON));
        assertEquals(20L, root.extract(IRON, 20, EXECUTE, EMPTY));
        assertEquals(amount - 20, root.get(IRON));
        assertEquals(10L, root.insert(IRON, 10, EXECUTE, EMPTY));
        assertEquals(amount - 10, root.get(IRON));
        inventory.extract(IRON, Long.MAX_VALUE, EXECUTE, EMPTY);
        assertTrue(external.detectChanges());
        assertFalse(root.contains(IRON));
        root.removeSource(external);
        inventory.insert(IRON, amount, EXECUTE, EMPTY);
        assertTrue(external.detectChanges());
        assertFalse(root.contains(IRON));
    }

    @Test
    public void refundsRemainderWhenDestinationCapacityChangesAfterSimulation() {
        LimitedStorageImpl source = new LimitedStorageImpl(100);
        LimitedStorageImpl destination = new LimitedStorageImpl(100) {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return super.insert(resource, action == EXECUTE ? Math.min(amount, 25) : amount, action, actor);
            }
        };
        source.insert(IRON, 100, EXECUTE, EMPTY);
        assertEquals(25L, TransferHelper.transfer(IRON, 50, EMPTY, source, destination, source));
        assertEquals(75L, source.getStored());
        assertEquals(25L, destination.getStored());
    }

    @Test
    public void retainsExactAggregateAndOnlyPublishesVisibleLongDeltas() {
        StorageImpl first = new StorageImpl();
        StorageImpl second = new StorageImpl();
        StorageImpl third = new StorageImpl();
        first.insert(IRON, Long.MAX_VALUE - 10, EXECUTE, EMPTY);
        second.insert(IRON, Long.MAX_VALUE, EXECUTE, EMPTY);
        third.insert(IRON, Long.MAX_VALUE, EXECUTE, EMPTY);
        List<Long> changes = new ArrayList<>();
        root.addListener(change -> changes.add(change.change()));
        root.addSource(first);
        root.addSource(second);
        root.addSource(third);
        assertEquals(Long.MAX_VALUE, root.get(IRON));
        assertEquals(
            Long.MAX_VALUE,
            root.getAll()
                .iterator()
                .next()
                .amount());
        assertEquals(Long.MAX_VALUE, root.getStored());
        assertEquals(Long.MAX_VALUE, root.extract(IRON, Long.MAX_VALUE, EXECUTE, EMPTY));
        assertEquals(Long.MAX_VALUE, root.get(IRON));
        assertEquals(Long.MAX_VALUE, root.extract(IRON, Long.MAX_VALUE, EXECUTE, EMPTY));
        assertEquals(Long.MAX_VALUE - 10, root.get(IRON));
        assertEquals(Arrays.asList(Long.MAX_VALUE - 10, 10L, -10L), changes);
        root.removeSource(third);
        assertEquals(0L, root.getStored());
        assertFalse(root.contains(IRON));
    }

    @Test
    public void mountingAnAlreadySaturatedDriveBalancesDiskRemovalAndDetach() {
        StorageImpl first = new StorageImpl();
        StorageImpl second = new StorageImpl();
        StorageImpl local = new StorageImpl();
        first.insert(IRON, Long.MAX_VALUE, EXECUTE, EMPTY);
        second.insert(IRON, 32, EXECUTE, EMPTY);
        local.insert(IRON, 7, EXECUTE, EMPTY);
        CompositeStorageImpl drive = new CompositeStorageImpl(MutableResourceListImpl.create());
        drive.addSource(first);
        drive.addSource(second);
        root.addSource(local);
        root.addSource(drive);
        assertEquals(Long.MAX_VALUE, root.get(IRON));
        drive.removeSource(first);
        assertEquals(39L, root.get(IRON));
        root.removeSource(drive);
        root.removeSource(drive);
        assertEquals(7L, root.get(IRON));
    }

    @Test
    public void copyingOverflowedResourceListsKeepsIndependentBalances() {
        MutableResourceList list = MutableResourceListImpl.orderPreserving();
        list.add(IRON, Long.MAX_VALUE);
        list.add(IRON, 40);
        MutableResourceList copy = list.copy();
        copy.remove(IRON, Long.MAX_VALUE);
        assertEquals(40L, copy.get(IRON));
        assertEquals(Long.MAX_VALUE, list.get(IRON));
        list.remove(IRON, 45);
        assertEquals(Long.MAX_VALUE - 5, list.get(IRON));
    }

    @Test
    public void singleDiskCapsPerKeyButCanAccumulateSeveralTypes() {
        ResourceKey copper = new ResourceKey() {};
        StorageImpl storage = new StorageImpl();
        assertEquals(Long.MAX_VALUE, storage.insert(IRON, Long.MAX_VALUE, EXECUTE, EMPTY));
        assertEquals(0L, storage.insert(IRON, 1, SIMULATE, EMPTY));
        assertEquals(0L, storage.insert(IRON, 1, EXECUTE, EMPTY));
        assertEquals(50L, storage.insert(copper, 50, EXECUTE, EMPTY));
        assertEquals(Long.MAX_VALUE, storage.getStored());
        assertEquals(Long.MAX_VALUE, storage.extract(IRON, Long.MAX_VALUE, EXECUTE, EMPTY));
        assertEquals(50L, storage.getStored());
    }

    private static final class PrioritizedDisk extends LimitedStorageImpl implements PriorityProvider {

        private final int insert;
        private final int extract;

        PrioritizedDisk(long capacity, int insert, int extract) {
            super(capacity);
            this.insert = insert;
            this.extract = extract;
        }

        @Override
        public int getInsertPriority() {
            return insert;
        }

        @Override
        public int getExtractPriority() {
            return extract;
        }
    }

    private static final class ExternalInventory extends StorageImpl implements ExternalStorageProvider {

        @Override
        public Iterator<ResourceAmount> iterator() {
            return getAll().iterator();
        }
    }
}
