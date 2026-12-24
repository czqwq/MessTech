package com.refinedmods.refinedstorage.legacy.storage;

import static com.refinedmods.refinedstorage.api.core.Action.EXECUTE;
import static com.refinedmods.refinedstorage.api.core.Action.SIMULATE;
import static org.junit.Assert.*;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.StorageImpl;
import com.refinedmods.refinedstorage.api.storage.limited.LimitedStorageImpl;
import com.refinedmods.refinedstorage.legacy.RSItem;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.RSNode;

public class RSStorageDataTest {

    private static final String KIND = "1k_storage_disk";

    private static RSStorageData repository() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Version", 1);
        tag.setTag("Disks", new NBTTagCompound());
        RSStorageData data = new RSStorageData("test");
        data.readFromNBT(tag);
        return data;
    }

    @Test
    public void limitsMatchUpstreamItemsAndForgeMillibuckets() {
        assertEquals(1024, RSStorage.capacity(KIND));
        assertEquals(65536, RSStorage.capacity("64k_storage_block"));
        assertEquals(64000, RSStorage.capacity("64b_fluid_storage_block"));
        assertEquals(4096000, RSStorage.capacity("4096b_fluid_storage_disk"));
        assertEquals(Long.MAX_VALUE, RSStorage.capacity("creative_storage_disk"));
        assertEquals(Long.MAX_VALUE, RSStorage.capacity("creative_fluid_storage_block"));
        assertEquals(0, RSStorage.capacity("unknown"));
    }

    @Test
    public void copiedReferencesNeverAcquireTwiceAndTheTooltipCountCannotAuthorizeDisassembly() {
        RSStorageData data = repository();
        NBTTagCompound reference = new NBTTagCompound();
        StorageDisk disk = data.resolve(reference, KIND);
        assertTrue(disk.acquire());
        NBTTagCompound clone = (NBTTagCompound) reference.copy();
        assertSame(disk, data.resolve(clone, KIND));
        assertFalse(
            data.resolve(clone, KIND)
                .acquire());
        assertNull(data.resolve(clone, "64k_storage_disk"));
        assertFalse(data.removeIfEmpty(clone, KIND));

        RSKey key = RSKeyTest.sampleItem("example:part");
        assertEquals(1024, disk.insert(key, Long.MAX_VALUE, EXECUTE, Actor.EMPTY));
        disk.release();
        assertEquals(0, clone.getLong(RSStorageData.USED));
        assertFalse(data.removeIfEmpty(clone, KIND));
        assertEquals(0, disk.extract(key, 1, EXECUTE, Actor.EMPTY));
        assertTrue(disk.acquire());
        assertEquals(1024, disk.extract(key, 1024, EXECUTE, Actor.EMPTY));
        disk.release();
        assertTrue(data.removeIfEmpty(reference, KIND));
        assertFalse(disk.acquire());
        assertFalse(disk.expand("4k_storage_disk"));
        assertNull(data.resolve(clone, KIND));
        data.writeToNBT(new NBTTagCompound());
    }

    @Test
    public void reloadRevokesOldHandlesAndLoosePartsCannotAllocateStorage() {
        RSStorageData data = repository();
        NBTTagCompound reference = new NBTTagCompound();
        assertNull(data.resolve(reference, "1k_storage_part"));
        assertTrue(reference.hasNoTags());
        StorageDisk previous = data.resolve(reference, KIND);
        assertTrue(previous.acquire());
        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        data.readFromNBT(save);
        StorageDisk current = data.resolve(reference, KIND);
        assertTrue(current.acquire());
        assertFalse(previous.inUse());
        RSKey key = RSKeyTest.sampleItem("example:part");
        assertEquals(0, previous.insert(key, 1, EXECUTE, Actor.EMPTY));
        assertFalse(previous.expand("4k_storage_disk"));
        assertEquals(1, current.insert(key, 1, EXECUTE, Actor.EMPTY));
        data.writeToNBT(save);
    }

    @Test
    public void interfaceReservesBothSidesWithoutPublishingTheirContents() {
        RSStorageData data = repository();
        RSNode node = new RSNode("disk_interface");
        RSItem medium = new RSItem(KIND);
        RSKey key = RSKeyTest.sampleItem("example:part");
        for (int slot : new int[] { 0, 3 }) {
            ItemStack stack = new ItemStack(medium);
            StorageDisk disk = data.resolve(RSStorage.tag(stack), KIND);
            assertTrue(disk.acquire());
            assertEquals(5, disk.insert(key, 5, EXECUTE, Actor.EMPTY));
            disk.release();
            node.setInventorySlotContents(slot, stack);
        }
        DiskMount mounted = new DiskMount(node, null, data);
        assertFalse(mounted.load());
        assertEquals(0, mounted.getStored());
        assertTrue(
            mounted.getSources()
                .isEmpty());
        assertEquals(0, mounted.root.get(key));
        assertEquals(DiskInterface.Result.BLOCKED, mounted.transfer(3));
        for (int slot : new int[] { 0, 3 }) {
            assertTrue(mounted.present(slot));
            assertFalse(
                data.resolve(RSStorage.tag(node.getStackInSlot(slot)), KIND)
                    .acquire());
        }
        mounted.root.addSource(new LimitedStorageImpl(100));
        assertEquals(DiskInterface.Result.PARTIAL, mounted.transfer(0));
        assertEquals(1, mounted.root.get(key));
        assertEquals(4, RSStorage.stored(node.getStackInSlot(0)));
        assertEquals(5, RSStorage.stored(node.getStackInSlot(3)));
        mounted.close();
        for (int slot : new int[] { 0, 3 }) {
            assertTrue(
                data.resolve(RSStorage.tag(node.getStackInSlot(slot)), KIND)
                    .acquire());
        }
    }

    @Test
    public void removingInterfaceDuringExternalInsertKeepsTheLeaseUntilRefundCompletes() {
        RSStorageData data = repository();
        RSNode node = new RSNode("disk_interface");
        ItemStack stack = new ItemStack(new RSItem(KIND));
        StorageDisk disk = data.resolve(RSStorage.tag(stack), KIND);
        RSKey key = RSKeyTest.sampleItem("example:part");
        assertTrue(disk.acquire());
        assertEquals(1, disk.insert(key, 1, EXECUTE, new RSPlayerActor("player")));
        disk.release();
        node.setInventorySlotContents(0, stack);
        DiskMount mounted = new DiskMount(node, null, data);
        assertFalse(mounted.load());
        mounted.root.addSource(new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                if (action == SIMULATE) return amount;
                mounted.close();
                assertFalse(disk.acquire());
                return 0;
            }
        });
        assertEquals(DiskInterface.Result.BLOCKED, mounted.transfer(0));
        assertTrue(disk.acquire());
        assertEquals(1, disk.getStored());
        assertEquals(0, mounted.root.get(key));
        assertEquals(
            "player",
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .get()
                .getSourceName());
        disk.release();
    }

    @Test
    public void mountedBlockRequiresExplicitVoidingAndOnlyCachesPhysicalStock() {
        RSNode node = new RSNode("1k_storage_block");
        DiskMount block = new DiskMount(node, null, repository());
        assertFalse(block.load());
        block.root.addSource(block);
        RSKey allowed = RSKeyTest.sampleItem("example:part");
        RSKey other = RSKeyTest.sampleItem("example:other");
        node.config.setBoolean("void", true);
        assertEquals(1024, block.root.insert(allowed, 2000, SIMULATE, Actor.EMPTY));
        node.config.setBoolean("blacklist", false);
        assertEquals(0, block.root.insert(allowed, 2000, SIMULATE, Actor.EMPTY));
        node.filters[0] = allowed;
        assertEquals(0, block.root.insert(other, 2000, EXECUTE, Actor.EMPTY));
        assertEquals(2000, block.root.insert(allowed, 2000, SIMULATE, Actor.EMPTY));
        assertEquals(0, block.root.get(allowed));
        assertEquals(2000, block.root.insert(allowed, 2000, EXECUTE, Actor.EMPTY));
        assertEquals(1024, block.root.get(allowed));
        assertEquals(1024, RSStorage.stored(node));
        node.config.setInteger("access", 1);
        assertEquals(0, block.root.extract(allowed, 1, EXECUTE, Actor.EMPTY));
        node.config.setInteger("access", 2);
        assertEquals(0, block.root.insert(allowed, 1, EXECUTE, Actor.EMPTY));
        node.filters[0] = other;
        assertEquals(1000, block.root.extract(allowed, 1000, EXECUTE, Actor.EMPTY));
        assertEquals(24, RSStorage.stored(node));
        block.close();
        assertEquals(0, block.root.get(allowed));
        assertEquals(0, block.root.getStored());
    }

    @Test
    public void remountingAReferencedBlockRestoresOneSourceWithoutStaleWriteAccess() {
        RSStorageData data = repository();
        RSNode node = new RSNode("1k_storage_block");
        DiskMount first = new DiskMount(node, null, data);
        assertFalse(first.load());
        first.root.addSource(first);
        RSKey key = RSKeyTest.sampleItem("example:part");
        assertEquals(500, first.root.insert(key, 500, EXECUTE, Actor.EMPTY));
        RSNode copy = new RSNode(node.id);
        copy.data.setString(RSStorageData.REFERENCE, node.data.getString(RSStorageData.REFERENCE));
        DiskMount second = new DiskMount(copy, null, data);
        assertTrue(second.load());
        second.root.addSource(second);
        assertEquals(0, second.root.get(key));
        node.data.removeTag(RSStorageData.REFERENCE);
        assertEquals(0, first.root.extract(key, 1, EXECUTE, Actor.EMPTY));
        assertEquals(0, first.root.insert(key, 1, EXECUTE, Actor.EMPTY));
        first.close();
        assertEquals(0, first.root.get(key));
        assertFalse(second.load());
        assertEquals(500, second.root.get(key));
        assertEquals(500, RSStorage.stored(copy));
        second.close();
        assertEquals(0, second.root.get(key));
    }

    @Test
    public void interfaceRetainsBlockedMediaAndTransfersOnlyMatchingResourcesInBothDirections() {
        RSNode node = new RSNode("disk_interface");
        StorageDisk disk = repository().resolve(new NBTTagCompound(), KIND);
        assertTrue(disk.acquire());
        RSKey allowed = RSKeyTest.sampleItem("example:part");
        RSKey other = RSKeyTest.sampleItem("example:other");
        disk.insert(allowed, 2, EXECUTE, Actor.EMPTY);
        disk.insert(other, 50, EXECUTE, Actor.EMPTY);
        node.filters[0] = other;
        LimitedStorageImpl network = new LimitedStorageImpl(1);
        assertEquals(DiskInterface.Result.PARTIAL, DiskInterface.transfer(node, disk, network));
        assertEquals(51, disk.getStored());
        assertEquals(DiskInterface.Result.BLOCKED, DiskInterface.transfer(node, disk, network));
        assertEquals(1, network.extract(allowed, 1, EXECUTE, Actor.EMPTY));
        assertEquals(DiskInterface.Result.COMPLETE, DiskInterface.transfer(node, disk, network));
        assertEquals(50, disk.getStored());
        assertEquals(50, disk.extract(other, 100, SIMULATE, Actor.EMPTY));
        node.config.setInteger("mode", 1);
        assertEquals(DiskInterface.Result.COMPLETE, DiskInterface.transfer(node, disk, network));
        assertEquals(51, disk.getStored());
        assertEquals(1, disk.extract(allowed, 100, SIMULATE, Actor.EMPTY));
        assertEquals(0, network.getStored());
    }

    @Test
    public void interfaceReinsertsShortfallIfTheNetworkRejectsAnAdvertisedInsert() {
        RSNode node = new RSNode("disk_interface");
        StorageDisk disk = repository().resolve(new NBTTagCompound(), KIND);
        assertTrue(disk.acquire());
        RSKey key = RSKeyTest.sampleItem("example:part");
        disk.insert(key, 1, EXECUTE, new RSPlayerActor("player"));
        StorageImpl network = new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return action == SIMULATE ? amount : 0;
            }
        };
        assertEquals(DiskInterface.Result.BLOCKED, DiskInterface.transfer(node, disk, network));
        assertEquals(1, disk.extract(key, 1, SIMULATE, Actor.EMPTY));
        assertEquals(
            "player",
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .get()
                .getSourceName());
        assertEquals(0, network.getStored());
    }

    @Test
    public void interfaceMovesPastARejectedResourceAndFindsLaterRefills() {
        RSNode node = new RSNode("disk_interface");
        StorageDisk disk = repository().resolve(new NBTTagCompound(), KIND);
        assertTrue(disk.acquire());
        RSKey blocked = RSKeyTest.sampleItem("example:blocked");
        RSKey second = RSKeyTest.sampleItem("example:second");
        RSKey third = RSKeyTest.sampleItem("example:third");
        disk.insert(blocked, 5, EXECUTE, Actor.EMPTY);
        disk.insert(second, 1, EXECUTE, Actor.EMPTY);
        StorageImpl network = new StorageImpl() {

            @Override
            public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
                return blocked.equals(resource) ? 0 : super.insert(resource, amount, action, actor);
            }
        };
        assertEquals(DiskInterface.Result.PARTIAL, DiskInterface.transfer(node, disk, network));
        assertEquals(DiskInterface.Result.BLOCKED, DiskInterface.transfer(node, disk, network));
        disk.insert(third, 1, EXECUTE, Actor.EMPTY);
        assertEquals(DiskInterface.Result.PARTIAL, DiskInterface.transfer(node, disk, network));
        node.filters[0] = blocked;
        assertEquals(DiskInterface.Result.COMPLETE, DiskInterface.transfer(node, disk, network));
        assertEquals(5, disk.getStored());
        assertEquals(1, network.extract(second, 1, SIMULATE, Actor.EMPTY));
        assertEquals(1, network.extract(third, 1, SIMULATE, Actor.EMPTY));
    }

    @Test
    public void cyclingCleanMediaEvictsIdleDisksButNeverEvictsAMountedOrUnsavedDisk() {
        RSStorageData data = repository();
        NBTTagCompound[] references = new NBTTagCompound[48];
        for (int i = 0; i < references.length; i++) {
            references[i] = new NBTTagCompound();
            data.resolve(references[i], KIND);
        }
        data.writeToNBT(new NBTTagCompound());
        StorageDisk active = data.resolve(references[0], KIND);
        assertTrue(active.acquire());
        StorageDisk dirty = data.resolve(references[1], KIND);
        assertTrue(dirty.acquire());
        dirty.insert(RSKeyTest.sampleItem("example:part"), 100, EXECUTE, Actor.EMPTY);
        dirty.release();
        StorageDisk old = data.resolve(references[2], KIND);
        for (int i = 3; i < references.length; i++) {
            StorageDisk disk = data.resolve(references[i], KIND);
            assertTrue(disk.acquire());
            disk.release();
        }
        assertSame(active, data.resolve(references[0], KIND));
        assertSame(dirty, data.resolve(references[1], KIND));
        assertEquals(100, dirty.getStored());
        assertFalse(old.acquire());
        assertNotSame(old, data.resolve(references[2], KIND));
    }

    @Test
    public void simulationsAndAutomationDoNotRewritePlayerHistory() {
        RSStorageData data = repository();
        StorageDisk disk = data.resolve(new NBTTagCompound(), KIND);
        assertTrue(disk.acquire());
        RSKey key = RSKeyTest.sampleItem("sample:component");
        RSPlayerActor first = new RSPlayerActor("first");
        data.setDirty(false);
        assertEquals(1024, disk.insert(key, 1234, SIMULATE, first));
        assertFalse(data.isDirty());
        assertEquals(0, disk.getStored());
        assertFalse(
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .isPresent());
        assertEquals(1000, disk.insert(key, 1000, EXECUTE, first));
        assertTrue(data.isDirty());
        assertEquals(24, disk.insert(key, 500, EXECUTE, Actor.EMPTY));
        assertEquals(1024, disk.extract(key, 2000, SIMULATE, new RSPlayerActor("second")));
        assertEquals(
            "first",
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .get()
                .getSourceName());
        assertEquals(1024, disk.extract(key, 2000, EXECUTE, Actor.EMPTY));
        assertFalse(
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .isPresent());
        StorageDisk fluid = data.resolve(new NBTTagCompound(), "64b_fluid_storage_disk");
        assertTrue(fluid.acquire());
        assertEquals(0, fluid.insert(key, 1000, EXECUTE, first));
    }

    @Test
    public void missingModEntriesRemainReservedAndEncodedWhenOtherStacksChange() {
        RSStorageData data = repository();
        NBTTagCompound reference = new NBTTagCompound();
        StorageDisk disk = data.resolve(reference, KIND);
        String id = reference.getString(RSStorageData.REFERENCE);
        assertTrue(disk.acquire());
        RSKey absentInGlobalRegistry = RSKeyTest.sampleItem("absent:legacy");
        assertEquals(1020, disk.insert(absentInGlobalRegistry, 1020, EXECUTE, new RSPlayerActor("last")));
        disk.release();
        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        NBTTagCompound missing = save.getCompoundTag("Disks")
            .getCompoundTag(id)
            .getTagList("Resources", 10)
            .getCompoundTagAt(0);
        assertEquals("last", missing.getString("By"));
        assertEquals(1020, missing.getLong("Amount"));
        RSStorageData reloaded = new RSStorageData("test");
        reloaded.readFromNBT(save);
        disk = reloaded.resolve(reference, KIND);
        assertTrue(disk.acquire());
        assertTrue(
            disk.getAll()
                .isEmpty());
        assertEquals(1020, disk.getStored());
        assertEquals(4, disk.insert(RSKeyTest.sampleItem("sample:component"), 128, EXECUTE, Actor.EMPTY));
        assertEquals(1024, disk.getStored());
        reloaded.writeToNBT(save);
        NBTTagList entries = save.getCompoundTag("Disks")
            .getCompoundTag(id)
            .getTagList("Resources", 10);
        assertEquals(2, entries.tagCount());
        assertEquals(missing, entries.getCompoundTagAt(1));
        reloaded.writeToNBT(save);
        assertSame(
            entries,
            save.getCompoundTag("Disks")
                .getCompoundTag(id)
                .getTagList("Resources", 10));
        assertSame(disk, reloaded.resolve(reference, KIND));
    }

    @Test
    public void inconsistentSavedDataCannotTurnIntoAnEmptyDisk() {
        RSStorageData data = repository();
        NBTTagCompound reference = new NBTTagCompound();
        reference.setLong(RSStorageData.USED, 12);
        assertNull(data.resolve(reference, KIND));
        reference.setString(RSStorageData.REFERENCE, "missing");
        assertNull(data.resolve(reference, KIND));
        assertFalse(data.removeIfEmpty(reference, KIND));
        NBTTagCompound fresh = new NBTTagCompound();
        StorageDisk disk = data.resolve(fresh, KIND);
        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        NBTTagCompound entry = new NBTTagCompound();
        entry.setLong("Amount", 1025);
        save.getCompoundTag("Disks")
            .getCompoundTag(disk.id)
            .getTagList("Resources", 10)
            .appendTag(entry);
        data.readFromNBT(save);
        assertNull(data.resolve(fresh, KIND));
        assertFalse(data.removeIfEmpty(fresh, KIND));
    }

    @Test
    public void upgradingPreservesIdentityAndContentsWithoutAllowingCrossTypeOrCreativeConversions() {
        assertTrue(DiskUpgrade.canUpgrade("1k_storage_block", "64k_storage_part"));
        assertTrue(DiskUpgrade.canUpgrade("64b_fluid_storage_disk", "1024b_fluid_storage_part"));
        assertFalse(DiskUpgrade.canUpgrade("64b_fluid_storage_disk", "64k_storage_part"));
        assertFalse(DiskUpgrade.canUpgrade("4k_storage_disk", "1k_storage_part"));
        assertFalse(DiskUpgrade.canUpgrade("4k_storage_disk", "4k_storage_part"));
        assertFalse(DiskUpgrade.canUpgrade("1k_storage_disk", "creative_storage_part"));
        assertFalse(DiskUpgrade.canUpgrade("1k_storage_part", "64k_storage_part"));
        RSStorageData data = repository();
        NBTTagCompound reference = new NBTTagCompound();
        StorageDisk disk = data.resolve(reference, KIND);
        assertTrue(disk.acquire());
        RSKey key = RSKeyTest.sampleItem("example:part");
        assertEquals(1024, disk.insert(key, 5000, EXECUTE, new RSPlayerActor("player")));
        assertFalse(disk.expand("64b_fluid_storage_disk"));
        assertFalse(disk.expand("4k_storage_block"));
        assertFalse(disk.expand("creative_storage_disk"));
        assertTrue(disk.expand("4k_storage_disk"));
        assertEquals(
            "player",
            disk.findTrackedResourceByActorType(key, RSPlayerActor.class)
                .get()
                .getSourceName());
        assertSame(disk, data.resolve(reference, "4k_storage_disk"));
        assertNull(data.resolve(reference, KIND));
        assertEquals(3072, disk.insert(key, 5000, EXECUTE, Actor.EMPTY));
        assertEquals(4096, disk.getStored());
        disk.release();
        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        data.readFromNBT(save);
        assertNull(data.resolve(reference, KIND));
        assertEquals(
            4096,
            data.resolve(reference, "4k_storage_disk")
                .getStored());
    }

    @Test
    public void creativeCapacityDoesNotWrapIntoNegativeCounts() {
        RSStorageData data = repository();
        StorageDisk disk = data.resolve(new NBTTagCompound(), "creative_storage_disk");
        assertTrue(disk.acquire());
        RSKey key = RSKeyTest.sampleItem("example:component");
        assertEquals(Long.MAX_VALUE - 1, disk.insert(key, Long.MAX_VALUE - 1, EXECUTE, Actor.EMPTY));
        assertEquals(1, disk.insert(key, 10, SIMULATE, Actor.EMPTY));
        assertEquals(1, disk.insert(key, 10, EXECUTE, Actor.EMPTY));
        assertEquals(Long.MAX_VALUE, disk.getStored());
        assertEquals(0, disk.insert(key, 1, EXECUTE, Actor.EMPTY));
        assertEquals(Long.MAX_VALUE, disk.extract(key, Long.MAX_VALUE, EXECUTE, Actor.EMPTY));
        assertEquals(0, disk.getStored());
    }
}
