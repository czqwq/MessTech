package com.refinedmods.refinedstorage.legacy.integration.nei;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSKeyTest;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;

public class ProcessingSlotsTest {

    private final RSKey key = RSKeyTest.sampleItem("example:part", new ItemStack(new Item().setMaxStackSize(16)));

    @Test
    public void splitsByStackLimitAfterApplyingBatchesAndGuaranteedCopies() {
        List<ResourceAmount> slots = new ArrayList<>();
        assertTrue(ProcessingSlots.append(slots, key, 3, 5, 2));
        assertEquals(List.of(new ResourceAmount(key, 16), new ResourceAmount(key, 14)), slots);
    }

    @Test
    public void exactCapacityAcceptedAndOversizedTransfersLeaveExistingEntriesAlone() {
        List<ResourceAmount> slots = new ArrayList<>();
        int count = RSPattern.PROCESSING_SLOTS;
        assertTrue(ProcessingSlots.append(slots, key, 16, count - 1, 1));
        assertFalse(ProcessingSlots.append(slots, key, Long.MAX_VALUE, Integer.MAX_VALUE, 2));
        assertFalse(ProcessingSlots.append(slots, key, 17, 1, 1));
        assertEquals(count - 1, slots.size());
        assertTrue(ProcessingSlots.append(slots, key, 16, 1, 1));
        assertFalse(ProcessingSlots.append(slots, key, 1, 1, 1));
        assertEquals(count, slots.size());
    }
}
