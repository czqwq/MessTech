package com.refinedmods.refinedstorage.legacy.automation;

import static net.minecraftforge.fluids.FluidContainerRegistry.BUCKET_VOLUME;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.impl.node.task.DefaultSchedulingMode;
import com.refinedmods.refinedstorage.api.network.impl.node.task.RandomSchedulingMode;
import com.refinedmods.refinedstorage.api.network.impl.node.task.RoundRobinSchedulingMode;
import com.refinedmods.refinedstorage.api.network.node.SchedulingMode;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;

/** Adapt the upstream importer and exporter transfer quotas to Forge's sided inventories and mB. */
final class RSTransfer {

    private static final String NEXT = "NextExport";
    private static final SchedulingMode DEFAULT = new DefaultSchedulingMode();
    private static final SchedulingMode RANDOM = new RandomSchedulingMode(Collections::shuffle);

    private RSTransfer() {}

    static void tick(RSNode node) {
        int interval = interval(node.upgrades("speed_upgrade"));
        if (RSAutomation.clock(node) % interval != 0) return;
        Storage adjacent = RSExternal.adjacent(node);
        if (adjacent == null) {
            if (node.is("exporter")) {
                for (int i = 0; i < node.filters.length; i++) {
                    if (node.filters[i] != null) RSAutomation.result(node, i, RSAutomation.DESTINATION_BLOCKED);
                }
            }
            return;
        }
        if (node.is("importer")) importOne(node, adjacent);
        else export(node, adjacent);
    }

    static int interval(int upgrades) {
        return 9 - 2 * Math.min(4, Math.max(0, upgrades));
    }

    static long quota(boolean importing, boolean fluid, boolean stack, long desired, long current) {
        long maximum = (fluid ? BUCKET_VOLUME : 1L) * (stack ? 64 : 1);
        if (desired <= 0) return maximum;
        if (importing) return current <= desired ? 0 : Math.min(maximum, current - desired);
        return current >= desired ? 0 : Math.min(maximum, desired - current);
    }

    // Speed and stack upgrades limit throughput. A regulated craft request covers the outstanding target.
    static long requestLimit(long limit, long desired, long current) {
        return desired <= 0 ? limit : Math.min(Integer.MAX_VALUE, Math.max(0, desired - current));
    }

    private static long current(RSNode node, RSKey key, long desired) {
        return desired > 0 ? RSExternal.count(node, key, node.config.getBoolean("fuzzy")) : 0;
    }

    private static void importOne(RSNode node, Storage adjacent) {
        RSExternal.importOne(adjacent, actual -> {
            if (!node.online()) return true;
            if (!node.matches(actual)) return false;
            long desired = RSRegulator.desired(node, actual);
            long limit = quota(
                true,
                actual.isFluid(),
                node.upgrades("stack_upgrade") > 0,
                desired,
                current(node, actual, desired));
            long moved = RSAutomation.move(node, actual, limit, adjacent, node.network.storage());
            return moved > 0 || RSAutomation.pending(node);
        });
    }

    private static void export(RSNode node, Storage adjacent) {
        List<SchedulingMode.ScheduledTask> tasks = new ArrayList<>();
        for (int i = 0; i < node.filters.length; i++) {
            int slot = i;
            RSKey filter = node.filters[slot];
            if (filter != null) tasks.add(() -> exportOne(node, adjacent, filter, slot));
        }
        if (tasks.isEmpty()) return;
        switch (node.config.getInteger("schedule")) {
            case 1 -> {
                int index = node.data.getInteger(NEXT);
                RoundRobinSchedulingMode.State state = new RoundRobinSchedulingMode.State(node::markDirty, index);
                new RoundRobinSchedulingMode(state).execute(tasks);
                if (state.getIndex() != index) node.data.setInteger(NEXT, state.getIndex());
            }
            case 2 -> RANDOM.execute(tasks);
            default -> DEFAULT.execute(tasks);
        }
    }

    private static boolean exportOne(RSNode node, Storage adjacent, RSKey filter, int slot) {
        if (!node.online()) return true;
        long desired = RSRegulator.desired(node, filter);
        long current = current(node, filter, desired);
        if (desired > 0 && !node.online()) return true;
        long limit = quota(false, filter.isFluid(), node.upgrades("stack_upgrade") > 0, desired, current);
        if (limit == 0) {
            RSAutomation.result(node, slot, RSAutomation.OK);
            return false;
        }
        RootStorage source = node.network.storage();
        boolean available = false;
        for (RSKey actual : RSAutomation.candidates(node, filter)) {
            long moved = RSAutomation.move(node, actual, limit, source, adjacent);
            if (!node.online() || node.network.storage() != source) return true;
            if (moved > 0 || RSAutomation.pending(node)) {
                RSAutomation.result(node, slot, moved > 0 ? RSAutomation.OK : RSAutomation.DESTINATION_BLOCKED);
                return true;
            }
            if (!available && source.get(actual) > 0) {
                available = source.extract(actual, limit, Action.SIMULATE, RSAutomation.MACHINE) > 0;
            }
        }
        if (available) {
            RSAutomation.result(node, slot, RSAutomation.DESTINATION_BLOCKED);
        } else if (node.upgrades("autocrafting_upgrade") > 0) {
            long target = requestLimit(limit, desired, current);
            long shortage = adjacent.insert(filter, target, Action.SIMULATE, RSAutomation.MACHINE);
            if (!node.online() || node.network.storage() != source) return true;
            if (shortage > 0) RSAutomation.request(node, slot, filter, Math.min(shortage, target));
            else RSAutomation.result(node, slot, RSAutomation.DESTINATION_BLOCKED);
        } else {
            RSAutomation.result(node, slot, RSAutomation.MISSING);
        }
        return false;
    }
}
