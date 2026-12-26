package com.refinedmods.refinedstorage.legacy.device;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.RSNode;

public class DeviceOptionTest {

    @Test
    public void exposerOnlyOffersRedstoneAndAccessControl() {
        RSNode node = new RSNode("exposer");
        assertEquals(Arrays.asList(DeviceOption.REDSTONE, DeviceOption.ACCESS), DeviceOption.forNode(node));
        assertEquals(0, node.filterSlots());
        assertEquals(0, node.upgradeSlots());
        DeviceOption.ACCESS.set(node, 2);
        DeviceOption.REDSTONE.set(node, 1);
        NBTTagCompound settings = new NBTTagCompound();
        node.writeConfig(settings);
        RSNode restored = new RSNode("exposer");
        restored.readConfig(settings);
        assertEquals(2, DeviceOption.ACCESS.value(restored));
        assertEquals(1, DeviceOption.REDSTONE.value(restored));
    }

    @Test
    public void prioritiesSupportBothAndIndependentUpdatesIncludingLegacyFallback() {
        RSNode drive = new RSNode("disk_drive");
        drive.priority = 12;
        DeviceOption button = DeviceOption.PRIORITIES;
        button.priorityMode(1)
            .set(drive, Integer.MIN_VALUE);
        assertEquals(Integer.MIN_VALUE, DeviceOption.INSERT.value(drive));
        assertEquals(12, DeviceOption.EXTRACT.value(drive));
        button.priorityMode(2)
            .set(drive, Integer.MAX_VALUE);
        assertEquals(Integer.MIN_VALUE, DeviceOption.INSERT.value(drive));
        assertEquals(Integer.MAX_VALUE, DeviceOption.EXTRACT.value(drive));
        button.priorityMode(0)
            .set(drive, -3);
        assertEquals(-3, DeviceOption.INSERT.value(drive));
        assertEquals(-3, DeviceOption.EXTRACT.value(drive));
    }

    @Test
    public void wideningAnAllowListDisarmsVoiding() {
        RSNode drive = new RSNode("disk_drive");
        assertFalse(DeviceOption.VOID.enabled(drive));
        DeviceOption.FILTER.set(drive, 0);
        assertFalse(DeviceOption.VOID.enabled(drive));
        drive.filters[0] = RSKeyTest.sampleItem("example:part");
        assertTrue(DeviceOption.VOID.enabled(drive));
        DeviceOption.VOID.set(drive, 1);
        DeviceOption.FUZZY.set(drive, 1);
        assertEquals(0, DeviceOption.VOID.value(drive));
        DeviceOption.VOID.set(drive, 1);
        DeviceOption.FILTER.set(drive, 1);
        assertEquals(0, DeviceOption.VOID.value(drive));
        assertFalse(DeviceOption.VOID.enabled(drive));
    }

    @Test
    public void storagePriorityOnlyAppliesToRelaysPassingStorage() {
        RSNode relay = new RSNode("relay");
        assertFalse(DeviceOption.PRIORITIES.enabled(relay));
        DeviceOption.ISOLATE.set(relay, 1);
        DeviceOption.CRAFTING.set(relay, 1);
        assertTrue(DeviceOption.canFilter(relay));
        assertFalse(DeviceOption.PRIORITIES.enabled(relay));
        DeviceOption.STORAGE.set(relay, 1);
        assertTrue(DeviceOption.PRIORITIES.enabled(relay));
        DeviceOption.ISOLATE.set(relay, 0);
        assertFalse(DeviceOption.canFilter(relay));
        assertFalse(DeviceOption.PRIORITIES.enabled(relay));
    }

    @Test
    public void relativeAdjustmentsClampToEachDevicesRange() {
        assertEquals(Long.MAX_VALUE, DeviceOption.adjust(Long.MAX_VALUE - 3, 10, 0, Long.MAX_VALUE));
        assertEquals(
            Integer.MIN_VALUE,
            DeviceOption.adjust(Integer.MIN_VALUE + 1, -100, Integer.MIN_VALUE, Integer.MAX_VALUE));
        assertEquals(0, DeviceOption.adjust(1, -10, 0, Long.MAX_VALUE));
        assertEquals(1, DeviceOption.adjust(1, -10, 1, Long.MAX_VALUE));
        assertEquals(64, DeviceOption.adjust(1, 100, 1, 64));
        assertEquals(21, DeviceOption.adjust(DeviceOption.adjust(1, 10, 1, 64), 10, 1, 64));
    }
}
