package com.refinedmods.refinedstorage.legacy.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.PatternLayout;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSink;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkDetails;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkProvider;
import com.refinedmods.refinedstorage.api.autocrafting.task.StepBehavior;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskImpl;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskListener;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;

/** Execution uses the actual RS2 task state machine. Processing inputs are staged until the sink owns them. */
final class CraftJob implements ExternalPatternSinkProvider, StepBehavior, TaskListener {

    final TaskImpl task;
    private final Set<Pattern> required;
    private final Map<ExternalPatternSinkId, CraftDelivery> deliveries = new LinkedHashMap<>();
    private int outstanding;
    private boolean cancelled;
    private CraftCatalog current;
    private boolean released;

    CraftJob(TaskImpl task, TaskSnapshot snapshot) {
        this.task = task;
        required = new HashSet<>(
            snapshot.patterns()
                .keySet());
        cancelled = snapshot.cancelled();
        for (TaskSnapshot.PatternSnapshot step : snapshot.patterns()
            .values()) {
            if (step.externalPattern() != null) outstanding += step.externalPattern()
                .pendingSinkIds()
                .size();
        }
    }

    static CraftJob read(NBTTagCompound data) {
        TaskSnapshot snapshot = RSTaskCodec.read(data.getCompoundTag("Task"));
        CraftJob job = new CraftJob(new TaskImpl(snapshot), snapshot);
        NBTTagList list = data.getTagList("Deliveries", NBT.TAG_COMPOUND);
        if (list.tagCount() > RSTaskCodec.MAX_PENDING) throw new IllegalArgumentException("Delivery count");
        for (int i = 0; i < list.tagCount(); ++i) {
            CraftDelivery delivery = CraftDelivery.read(list.getCompoundTagAt(i), snapshot);
            if (job.deliveries.put(delivery.sink, delivery) != null) {
                throw new IllegalArgumentException("Duplicate processing buffer");
            }
        }
        return job;
    }

    NBTTagCompound write() {
        NBTTagCompound data = new NBTTagCompound();
        data.setTag("Task", RSTaskCodec.write(task.createSnapshot()));
        NBTTagList list = new NBTTagList();
        for (CraftDelivery delivery : deliveries.values()) list.appendTag(delivery.write());
        data.setTag("Deliveries", list);
        return data;
    }

    void collectBusy(Set<RSNode> busy, RSNetwork network, CraftCatalog catalog) {
        for (Pattern pattern : required) {
            RSNode provider = catalog.provider(pattern);
            if (provider != null && provider.network == network) busy.add(provider);
        }
    }

    boolean finished() {
        return task.getState() == TaskState.COMPLETED && deliveries.isEmpty();
    }

    boolean cancelled() {
        return cancelled;
    }

    boolean cancel() {
        if (cancelled || finished()) return false;
        // Already delivered inputs belong to the machine. Only undelivered resources and actual task inventory
        // can be returned. Processing outputs still arriving after cancellation remain ordinary network stock.
        for (TaskSnapshot.PatternSnapshot p : task.createSnapshot()
            .patterns()
            .values()) {
            if (p.externalPattern() == null) continue;
            for (ExternalPatternSinkId sink : p.externalPattern()
                .pendingSinkIds()) {
                CraftMachines.received(sink, task.getId());
            }
        }
        task.cancel();
        cancelled = true;
        return true;
    }

    boolean step(RootStorage storage, CraftCatalog catalog) {
        TaskState before = task.getState();
        if (before == TaskState.RETURNING_INTERNAL_STORAGE || before == TaskState.COMPLETED) {
            boolean changed = send(storage, null);
            if (!deliveries.isEmpty()) return changed;
            return task.step(storage, this, this, this) || changed || task.getState() != before;
        }
        boolean delivered = send(storage, catalog);
        if (!deliveries.isEmpty()) return delivered;
        current = catalog;
        released = false;
        try {
            boolean changed = task.step(storage, this, this, this);
            // Dispatch after stepping, so a synchronously returned machine output can be claimed by the
            // iteration that just consumed these inputs. Never send a real machine a simulation's copies.
            boolean sent = send(storage, catalog);
            return delivered || changed || sent || released || before != task.getState();
        } finally {
            current = null;
        }
    }

    private boolean send(RootStorage storage, CraftCatalog catalog) {
        boolean changed = false;
        var it = deliveries.values()
            .iterator();
        while (it.hasNext()) {
            CraftDelivery delivery = it.next();
            changed |= delivery.send(catalog == null ? storage : delivery.target(catalog));
            if (delivery.empty()) it.remove();
        }
        return changed;
    }

    @Override
    public boolean canStep(Pattern pattern) {
        RSNode provider = current.provider(pattern);
        if (provider == null) return false;
        // AutocrafterBlockEntity.getTickRate / getSteps, for the four supported speed upgrade slots.
        int tickRate = 10 - 2 * provider.upgrades("speed_upgrade");
        return RSNetworks.ticks() % Math.max(2, tickRate) == 0;
    }

    @Override
    public int getSteps(Pattern pattern) {
        RSNode provider = current.provider(pattern);
        return provider == null ? 0 : 1 + provider.upgrades("speed_upgrade");
    }

    @Override
    public List<ExternalPatternSink> getSinksByPatternLayout(PatternLayout layout) {
        List<ExternalPatternSink> sinks = new ArrayList<>();
        Set<RSNode> heads = new HashSet<>();
        for (RSNode source : current.forLayout(layout)) {
            if (!source.online()) continue;
            RSNode head = CraftMachines.head(source);
            if (head != null && heads.add(head) && RSExternal.adjacent(head) != null) sinks.add(new Sink(head));
        }
        return sinks;
    }

    @Override
    public void receivedExternalIteration(Pattern pattern, ExternalPatternSinkId sinkId) {
        if (outstanding > 0) outstanding--;
        released = true;
        CraftMachines.received(sinkId, task.getId());
    }

    private final class Sink implements ExternalPatternSink {

        private final RSNode node;
        private final ExternalPatternSinkId id;

        Sink(RSNode node) {
            this.node = node;
            id = CraftMachines.id(node);
        }

        @Override
        public Result insertAll(Pattern pattern, Collection<ResourceAmount> items, Action action) {
            if (action == Action.SIMULATE) {
                if (outstanding >= RSTaskCodec.MAX_PENDING || CraftMachines.locked(node)) return Result.LOCKED;
                CraftDelivery staged = deliveries.get(id);
                boolean fits = staged == null ? RSExternal.canInsertAll(node, items)
                    : staged.pattern.equals(pattern) && staged.canAppend(node, items);
                return fits ? Result.ACCEPTED : Result.REJECTED;
            }
            // TaskImpl calls EXECUTE on the selected sink immediately after a successful simulation.
            deliveries.computeIfAbsent(id, key -> new CraftDelivery(key, pattern, node.facing))
                .stage(items);
            outstanding++;
            CraftMachines.accepted(node, task.getId());
            return Result.ACCEPTED;
        }

        @Override
        public ExternalPatternSinkId getId() {
            return id;
        }

        @Override
        public ExternalPatternSinkDetails getDetails() {
            return null;
        }
    }
}
