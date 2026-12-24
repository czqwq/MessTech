package com.refinedmods.refinedstorage.legacy.integration.nei;

import java.util.List;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;

/** Split one NEI entry without changing the order or combining different machine input positions. */
final class ProcessingSlots {

    private ProcessingSlots() {}

    static boolean append(List<ResourceAmount> slots, RSKey key, long perBatch, int batches, long copies) {
        long limit = RSPattern.limit(key);
        long remainingSlots = RSPattern.PROCESSING_SLOTS - slots.size();
        // Compare first: the fluid count can already occupy a long before a bookmark multiplier is applied.
        if (limit <= 0 || remainingSlots <= 0
            || perBatch <= 0
            || batches <= 0
            || copies <= 0
            || perBatch > limit * remainingSlots / batches / copies) return false;
        long remaining = perBatch * batches * copies;
        while (remaining > 0) {
            long part = Math.min(remaining, limit);
            slots.add(new ResourceAmount(key, part));
            remaining -= part;
        }
        return true;
    }
}
