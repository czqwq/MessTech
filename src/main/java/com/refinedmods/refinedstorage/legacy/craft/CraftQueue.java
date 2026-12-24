package com.refinedmods.refinedstorage.legacy.craft;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageListener;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;

/** The queue lives on the provider, so split networks and chunk reloads cannot execute a job twice. */
final class CraftQueue implements RootStorageListener {

    final RSNode node;
    final CraftData data;
    final NBTTagCompound entry;
    final Map<TaskId, CraftJob> jobs = new LinkedHashMap<>();
    private final NBTTagList unreadable = new NBTTagList();
    private RSNetwork network;
    private RootStorage storage;
    private boolean dirty;

    CraftQueue(RSNode node, CraftData data, NBTTagCompound entry) {
        this.node = node;
        this.data = data;
        this.entry = entry;
        NBTTagList list = entry.getTagList("Tasks", NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            try {
                CraftJob job = CraftJob.read(tag, entry.getString("Id"));
                if (jobs.putIfAbsent(job.task.getId(), job) != null) {
                    throw new IllegalArgumentException("Duplicate crafting job");
                }
            } catch (RuntimeException exception) {
                // A missing item or fluid after a pack update must not erase the other jobs or this reservation.
                unreadable.appendTag(tag);
                RefinedStorage.LOG.error(
                    "Retaining unreadable crafting task at {}, {}, {}",
                    node.xCoord,
                    node.yCoord,
                    node.zCoord,
                    exception);
            }
        }
    }

    boolean empty() {
        return jobs.isEmpty() && unreadable.tagCount() == 0;
    }

    boolean pending(TaskId task, ExternalPatternSinkId sink) {
        CraftJob job = jobs.get(task);
        return job == null ? RSTaskCodec.pending(unreadable, task, sink) : job.pending(sink);
    }

    void markChanged() {
        if (dirty) return;
        dirty = true;
        data.markDirty();
    }

    void flush() {
        if (!dirty) return;
        NBTTagList list = new NBTTagList();
        for (CraftJob job : jobs.values()) list.appendTag(job.write());
        for (int i = 0; i < unreadable.tagCount(); ++i) list.appendTag(unreadable.getCompoundTagAt(i));
        entry.setTag("Tasks", list);
        dirty = false;
    }

    void attach() {
        if (!node.online()) return;
        if (network == node.network && storage == network.storage()) return;
        detach();
        network = node.network;
        storage = network.storage();
        storage.addListener(this);
    }

    void detach() {
        if (storage != null) storage.removeListener(this);
        storage = null;
        network = null;
    }

    boolean attached(RSNetwork candidate) {
        return candidate != null && network == candidate && node.network == candidate && node.online();
    }

    boolean reserve(CraftJob job, CraftCatalog catalog) {
        if (!attached(node.network) || jobs.putIfAbsent(job.task.getId(), job) != null) return false;
        markChanged();
        job.step(storage, catalog);
        if (job.task.getState() == TaskState.RUNNING) return true;
        // A provider changed between simulation and execution. Undo the part actually extracted, retaining
        // any excess in RETURNING_INTERNAL_STORAGE until space becomes available.
        job.cancel();
        job.step(storage, null);
        if (job.finished()) jobs.remove(job.task.getId());
        return false;
    }

    void tick() {
        if (jobs.isEmpty() || !attached(node.network)) return;
        CraftCatalog catalog = null;
        var iterator = jobs.values()
            .iterator();
        while (iterator.hasNext()) {
            CraftJob job = iterator.next();
            if (job.task.getState() == TaskState.RETURNING_INTERNAL_STORAGE && RSNetworks.ticks() % 10 != 0) continue;
            if (catalog == null) catalog = CraftCatalog.get(network);
            if (job.step(storage, catalog)) markChanged();
            if (job.finished()) {
                iterator.remove();
                markChanged();
                RSCrafting.completed(job);
            }
        }
    }

    int cancel(TaskId selected) {
        int count = 0;
        for (CraftJob job : jobs.values()) {
            if (selected != null && !job.task.getId()
                .equals(selected)) continue;
            if (job.cancel()) count++;
        }
        if (count > 0) markChanged();
        return count;
    }

    void broken() {
        cancel(null);
        RootStorage returnTo = node.online() ? node.network.storage() : null;
        detach();
        if (returnTo == null) return;
        var iterator = jobs.values()
            .iterator();
        while (iterator.hasNext()) {
            CraftJob job = iterator.next();
            if (job.step(returnTo, null)) markChanged();
            if (job.finished()) {
                iterator.remove();
                markChanged();
                RSCrafting.completed(job);
            }
        }
    }

    @Override
    public long beforeInsert(ResourceKey resource, long amount) {
        return claim(resource, amount, true);
    }

    @Override
    public long afterInsert(ResourceKey resource, long amount) {
        return claim(resource, amount, false);
    }

    private long claim(ResourceKey resource, long amount, boolean intercept) {
        if (amount <= 0 || !attached(node.network)) return 0;
        long remaining = amount;
        for (CraftJob job : jobs.values()) {
            if (job.cancelled() || job.task.getState() != TaskState.RUNNING) continue;
            long taken = intercept ? job.task.beforeInsert(resource, remaining)
                : job.task.afterInsert(resource, remaining);
            remaining -= taken;
            if (remaining == 0) break;
        }
        if (amount > remaining) markChanged();
        return amount - remaining;
    }

    @Override
    public void changed(MutableResourceList.OperationResult change) {
        // Only actual insertions can satisfy a machine order. A disk mount merely changes the storage view.
    }
}
