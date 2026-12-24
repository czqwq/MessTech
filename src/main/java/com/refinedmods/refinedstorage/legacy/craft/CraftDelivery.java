package com.refinedmods.refinedstorage.legacy.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.autocrafting.Pattern;
import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;

/**
 * Once TaskImpl has extracted its iteration the inputs belong to this buffer. Only an actual accepted amount
 * leaves it. A machine changing its mind between simulation and execution cannot void or duplicate a batch.
 */
final class CraftDelivery {

    final ExternalPatternSinkId sink;
    final Pattern pattern;
    private final int facing;
    private final Map<ResourceKey, Long> remaining = new LinkedHashMap<>();

    CraftDelivery(ExternalPatternSinkId sink, Pattern pattern, int facing) {
        this.sink = sink;
        this.pattern = pattern;
        this.facing = facing;
    }

    boolean empty() {
        return remaining.isEmpty();
    }

    /** The caller discards the entire scratch inventory on overflow. Never mutate the live staging buffer here. */
    boolean copyTo(MutableResourceList stock) {
        for (Map.Entry<ResourceKey, Long> input : remaining.entrySet()) {
            if (stock.get(input.getKey()) > Long.MAX_VALUE - input.getValue()) return false;
            stock.add(input.getKey(), input.getValue());
        }
        return true;
    }

    void stage(Collection<ResourceAmount> items) {
        for (ResourceAmount item : items) remaining.merge(item.resource(), item.amount(), Math::addExact);
    }

    boolean canAppend(RSNode node, Collection<ResourceAmount> items) {
        if (node.facing != facing || node.config.getInteger("lock") == 2) return false;
        List<ResourceAmount> all = new ArrayList<>(items);
        remaining.forEach((key, amount) -> all.add(new ResourceAmount(key, amount)));
        return RSExternal.canInsertAll(node, all);
    }

    Storage target(CraftCatalog catalog) {
        RSNode destination = CraftMachines.lookup(sink);
        if (destination == null || destination.facing != facing || !destination.online()) return null;
        for (RSNode source : catalog.forLayout(pattern.layout())) {
            if (source.online() && CraftMachines.head(source) == destination) return RSExternal.adjacent(destination);
        }
        return null;
    }

    boolean send(Storage target) {
        if (target == null) return false;
        boolean changed = false;
        var iterator = remaining.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            long amount = entry.getValue();
            long accepted = target.insert(entry.getKey(), amount, Action.EXECUTE, Actor.EMPTY);
            if (accepted <= 0) continue;
            if (accepted >= amount) iterator.remove();
            else entry.setValue(amount - accepted);
            changed = true;
        }
        return changed;
    }

    NBTTagCompound write() {
        NBTTagCompound result = new NBTTagCompound();
        result.setString(
            "Sink",
            sink.id()
                .toString());
        result.setString(
            "Pattern",
            pattern.id()
                .toString());
        result.setInteger("Face", facing);
        NBTTagList resources = new NBTTagList();
        remaining.forEach((key, amount) -> {
            NBTTagCompound entry = ((RSKey) key).write();
            entry.setLong("Amount", amount);
            resources.appendTag(entry);
        });
        result.setTag("Inputs", resources);
        return result;
    }

    static CraftDelivery read(NBTTagCompound tag, TaskSnapshot snapshot) {
        UUID id = UUID.fromString(tag.getString("Pattern"));
        Pattern pattern = snapshot.patterns()
            .keySet()
            .stream()
            .filter(p -> id.equals(p.id()))
            .findFirst()
            .orElseGet(
                () -> snapshot.completedPatterns()
                    .stream()
                    .map(TaskSnapshot.PatternSnapshot::pattern)
                    .filter(p -> id.equals(p.id()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Pattern")));
        ExternalPatternSinkId sink = new ExternalPatternSinkId(UUID.fromString(tag.getString("Sink")));
        int facing = tag.getInteger("Face");
        if (!tag.hasKey("Face", NBT.TAG_INT) || facing < 0 || facing > 5) throw new IllegalArgumentException("Face");
        CraftDelivery delivery = new CraftDelivery(sink, pattern, facing);
        NBTTagList entries = RSTaskCodec.list(tag, "Inputs", RSTaskCodec.MAX_KEYS);
        if (entries.tagCount() < 1) throw new IllegalArgumentException("Processing batch");
        for (int i = 0; i < entries.tagCount(); ++i) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            RSKey key = RSKey.read(entry);
            long amount = entry.getLong("Amount");
            if (key == null || !entry.hasKey("Amount", NBT.TAG_LONG)
                || amount <= 0
                || delivery.remaining.put(key, amount) != null) {
                throw new IllegalArgumentException("Processing resource");
            }
        }
        return delivery;
    }
}
