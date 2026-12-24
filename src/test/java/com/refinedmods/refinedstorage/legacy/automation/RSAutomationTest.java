package com.refinedmods.refinedstorage.legacy.automation;

import static com.refinedmods.refinedstorage.legacy.RSKeyTest.sampleItem;
import static org.junit.Assert.*;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

public class RSAutomationTest {

    @Test
    public void regulatorSeparatesPhysicalQuotaFromOutstandingCraftOrder() {
        assertEquals(1, RSTransfer.quota(false, false, false, 128, 40));
        assertEquals(64, RSTransfer.quota(false, false, true, 128, 40));
        assertEquals(88, RSTransfer.requestLimit(1, 128, 40));
        assertEquals(0, RSTransfer.requestLimit(1, 128, 129));
        assertEquals(64, RSTransfer.requestLimit(64, 0, 0));
        assertEquals(Integer.MAX_VALUE, RSTransfer.requestLimit(1, Long.MAX_VALUE, 0));
        assertEquals(0, RSTransfer.quota(true, false, true, 128, 128));
        assertEquals(10, RSTransfer.quota(true, false, true, 128, 138));
        assertEquals(1000, RSTransfer.quota(false, true, false, 64000, 0));
        assertEquals(1500, RSTransfer.quota(true, true, true, 64000, 65500));
    }

    @Test
    public void rejectedRefundStaysWithTheImporterAndBlocksFurtherMoves() {
        RSNode importer = new RSNode("importer");
        RSKey key = sampleItem("example:stock");
        StorageImpl source = new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return actor == Actor.EMPTY ? super.insert(resource, amount, action, actor) : 0;
            }
        };
        StorageImpl destination = new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return super.insert(resource, action == Action.EXECUTE ? Math.min(amount, 3) : amount, action, actor);
            }
        };
        source.insert(key, 16, Action.EXECUTE, Actor.EMPTY);
        assertEquals(3, RSAutomation.move(importer, key, 10, source, destination));
        assertTrue(RSAutomation.pending(importer));
        assertEquals(0, RSAutomation.move(importer, key, 6, source, destination));
        assertEquals(6, source.getStored());
        assertEquals(3, destination.getStored());
        ItemStack drop = key.item(1);
        RSAutomation.writeDrop(importer, drop);
        NBTTagCompound cargo = drop.getTagCompound()
            .getCompoundTag("RSAutomation")
            .getCompoundTag("TransferRemainder");
        assertEquals(7, cargo.getLong("Amount"));
        assertEquals(key.write(), cargo.getCompoundTag("Key"));
    }

    @Test
    public void monitorNeverConsumesABucketOnShortDrainAndRefundsOnBucketRace() {
        RSNode monitor = new RSNode("storage_monitor");
        RSKey bucket = sampleItem("example:bucket");
        RSKey fluid = sampleItem("example:fluid");
        StorageImpl storage = new StorageImpl() {

            @Override
            public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
                if (resource.equals(bucket) && action == Action.EXECUTE && actor == Actor.EMPTY) return 0;
                return super.extract(resource, amount, action, actor);
            }
        };
        storage.insert(bucket, 1, Action.EXECUTE, Actor.EMPTY);
        storage.insert(fluid, 999, Action.EXECUTE, Actor.EMPTY);
        assertFalse(RSStorageMonitor.takeBucket(monitor, storage, RSAutomation.MACHINE, fluid, bucket));
        assertEquals(999, storage.extract(fluid, 1000, Action.SIMULATE, Actor.EMPTY));
        assertEquals(1, storage.extract(bucket, 1, Action.SIMULATE, Actor.EMPTY));
        storage.insert(fluid, 1, Action.EXECUTE, Actor.EMPTY);
        assertFalse(RSStorageMonitor.takeBucket(monitor, storage, Actor.EMPTY, fluid, bucket));
        assertEquals(1000, storage.extract(fluid, 1000, Action.SIMULATE, Actor.EMPTY));
        assertTrue(RSStorageMonitor.takeBucket(monitor, storage, RSAutomation.MACHINE, fluid, bucket));
        assertEquals(0, storage.getStored());
        assertFalse(RSAutomation.pending(monitor));
    }

    @Test
    public void indicatorsArePerFilterSlotAndNeverFollowAReplacementFilter() {
        RSNode exporter = new RSNode("exporter") {

            @Override
            public boolean online() {
                return true;
            }
        };
        exporter.filters[1] = exporter.filters[8] = sampleItem("example:stock");
        RSAutomation.result(exporter, 1, RSAutomation.MISSING);
        RSAutomation.result(exporter, 8, RSAutomation.DESTINATION_BLOCKED);
        assertEquals(2, RSAutomation.status(exporter, 1));
        assertEquals(1, RSAutomation.status(exporter, 8));
        exporter.filters[1] = sampleItem("example:other");
        assertEquals(0, RSAutomation.status(exporter, 1));
        RSAutomation.result(exporter, 8, RSAutomation.OK);
        assertEquals(0, RSAutomation.status(exporter, 8));
        assertEquals(0, RSAutomation.status(exporter, 9));
    }

    @Test
    public void interfaceOnlyAcceptsInputAndExposesOutputWhileValid() {
        RSInterfaceNode iface = new RSInterfaceNode();
        ItemStack stack = sampleItem("example:stock").item(1);
        assertTrue(iface.canInsertItem(9, stack, 0));
        assertFalse(iface.canInsertItem(0, stack, 0));
        assertTrue(iface.canExtractItem(0, stack, 0));
        assertFalse(iface.canExtractItem(9, stack, 0));
        iface.invalidate();
        assertFalse(iface.canInsertItem(9, stack, 0));
        assertFalse(iface.canExtractItem(0, stack, 0));
    }

    @Test
    public void detectorChecksTheBoundaryWithoutSubtractingCounts() {
        assertTrue(RSAutomation.compare(0, Long.MAX_VALUE, Long.MAX_VALUE));
        assertFalse(RSAutomation.compare(1, 10, 10));
        assertTrue(RSAutomation.compare(2, 0, 0));
        assertFalse(RSAutomation.compare(3, 10, 10));
        assertTrue(RSAutomation.compare(4, 10, 10));
        assertTrue(RSAutomation.compare(5, 0, Long.MAX_VALUE));
    }
}
