package com.refinedmods.refinedstorage.legacy.craft;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;

/** AutocrafterBlockEntity's chaining, dispatch identity and lock modes adapted to loaded Forge tiles. */
final class CraftMachines {

    private static final int MAX_CHAINED_AUTOCRAFTERS = 8;
    private static final Map<ExternalPatternSinkId, RSNode> LOADED = new HashMap<>();

    private CraftMachines() {}

    static RSNode head(RSNode provider) {
        RSNode node = provider;
        for (int i = 0; i < MAX_CHAINED_AUTOCRAFTERS; ++i) {
            if (!(node.target() instanceof RSNode next) || !next.is("autocrafter")) return node;
            if (next == provider || next.network != provider.network || !next.online()) return null;
            node = next;
        }
        return null;
    }

    static ExternalPatternSinkId id(RSNode node) {
        NBTTagCompound data = node.data;
        ExternalPatternSinkId id = new ExternalPatternSinkId(
            new UUID(data.getLong("SinkMost"), data.getLong("SinkLeast")));
        if (!data.hasKey("SinkMost") || !data.hasKey("SinkLeast")
            || (LOADED.containsKey(id) && LOADED.get(id) != node)) {
            id = ExternalPatternSinkId.create();
            data.setLong(
                "SinkMost",
                id.id()
                    .getMostSignificantBits());
            data.setLong(
                "SinkLeast",
                id.id()
                    .getLeastSignificantBits());
            node.markDirty();
        }
        if (LOADED.put(id, node) != node) checkOutputLock(node, id);
        return id;
    }

    private static void checkOutputLock(RSNode node, ExternalPatternSinkId id) {
        if (node.config.getInteger("lock") != 3 || !node.data.hasKey("LockTask")) return;
        String queue = node.data.getString("LockQueue");
        CraftData data = CraftData.get(node.getWorldObj());
        if (data == null) return;
        try {
            TaskId task = new TaskId(UUID.fromString(node.data.getString("LockTask")));
            if (queue.isEmpty()) {
                String migrated = data.findLockQueue(task, id);
                if (migrated == null) unlock(node);
                else {
                    node.data.setString("LockQueue", migrated);
                    node.markDirty();
                }
            } else if (!data.pending(queue, task, id)) unlock(node);
        } catch (IllegalArgumentException malformedTask) {
            unlock(node);
        }
    }

    static RSNode lookup(ExternalPatternSinkId id) {
        return LOADED.get(id);
    }

    static void remove(RSNode node) {
        if (!node.data.hasKey("SinkMost")) return;
        UUID id = new UUID(node.data.getLong("SinkMost"), node.data.getLong("SinkLeast"));
        LOADED.remove(new ExternalPatternSinkId(id), node);
    }

    static void clear() {
        LOADED.clear();
    }

    static void tick(RSNode node) {
        NBTTagCompound data = node.data;
        int mode = node.config.getInteger("lock");
        if (mode != data.getInteger("LockMode")) {
            data.setInteger("LockMode", mode);
            data.removeTag("LockPowered");
            unlock(node);
            node.markDirty();
        }
        if (mode != 1) return;
        boolean powered = node.powered();
        boolean previous = data.getBoolean("LockPowered");
        if (powered == previous) return;
        if (!powered) unlock(node);
        data.setBoolean("LockPowered", powered);
        node.markDirty();
    }

    static boolean locked(RSNode node) {
        if (node == null || !node.online()) return true;
        return switch (node.config.getInteger("lock")) {
            case 1, 3 -> node.data.hasKey("LockTask");
            case 2 -> !RSExternal.empty(node);
            case 4 -> !node.powered();
            case 5 -> node.powered();
            default -> false;
        };
    }

    static void accepted(RSNode node, TaskId task, String queue) {
        int mode = node.config.getInteger("lock");
        if (mode == 1 || mode == 3) {
            node.data.setString("LockTask", task.toString());
            if (mode == 3) node.data.setString("LockQueue", queue);
            node.data.setInteger("LockMode", mode);
            node.markDirty();
        }
    }

    static void received(ExternalPatternSinkId sink, TaskId task) {
        RSNode node = lookup(sink);
        if (node != null && node.config.getInteger("lock") == 3
            && node.data.getString("LockTask")
                .equals(task.toString())) {
            unlock(node);
        }
    }

    static void unlock(RSNode node) {
        if (node == null || !node.data.hasKey("LockTask")) return;
        node.data.removeTag("LockTask");
        node.data.removeTag("LockQueue");
        node.markDirty();
    }
}
