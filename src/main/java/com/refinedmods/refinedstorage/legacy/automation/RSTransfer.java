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
        if (adjacent == null) return;
        if (node.is("importer")) importOne(node, adjacent);
        else export(node, adjacent, interval);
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

    private static long quota(RSNode node, RSKey key) {
        long desired = RSRegulator.desired(node, key);
        long current = desired > 0 ? RSExternal.count(node, key, node.config.getBoolean("fuzzy")) : 0;
        return quota(node.is("importer"), key.isFluid(), node.upgrades("stack_upgrade") > 0, desired, current);
    }

    private static void importOne(RSNode node, Storage adjacent) {
        RSExternal.importOne(adjacent, actual -> {
            if (!node.matches(actual)) return false;
            long moved = RSAutomation.move(node, actual, quota(node, actual), adjacent, node.network.storage());
            return moved > 0 || RSAutomation.pending(node);
        });
    }

    private static void export(RSNode node, Storage adjacent, int interval) {
        List<SchedulingMode.ScheduledTask> tasks = new ArrayList<>();
        for (RSKey filter : node.filters) {
            if (filter != null) tasks.add(() -> exportOne(node, adjacent, filter, interval));
        }
        if (tasks.isEmpty()) return;
        switch (node.config.getInteger("schedule")) {
            case 1 -> {
                int index = Math.floorMod(node.data.getInteger(NEXT), tasks.size());
                RoundRobinSchedulingMode.State state = new RoundRobinSchedulingMode.State(node::markDirty, index);
                new RoundRobinSchedulingMode(state).execute(tasks);
                if (state.getIndex() != index) node.data.setInteger(NEXT, state.getIndex());
            }
            case 2 -> RANDOM.execute(tasks);
            default -> DEFAULT.execute(tasks);
        }
    }

    private static boolean exportOne(RSNode node, Storage adjacent, RSKey filter, int interval) {
        long limit = quota(node, filter);
        if (limit == 0) return false;
        RootStorage source = node.network.storage();
        boolean available = false;
        for (RSKey actual : RSAutomation.candidates(node, filter)) {
            long moved = RSAutomation.move(node, actual, limit, source, adjacent);
            if (moved > 0 || RSAutomation.pending(node)) return true;
            available |= source.get(actual) > 0;
        }
        if (!available && node.upgrades("autocrafting_upgrade") > 0) {
            long shortage = adjacent.insert(filter, limit, Action.SIMULATE, RSAutomation.MACHINE);
            RSAutomation.request(node, filter, shortage, interval);
        }
        return false;
    }
}
