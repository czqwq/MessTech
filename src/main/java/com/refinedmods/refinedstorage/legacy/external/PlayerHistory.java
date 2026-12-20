package com.refinedmods.refinedstorage.legacy.external;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorageListener;
import com.refinedmods.refinedstorage.api.storage.tracked.TrackedResource;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

/** The grid's last-player information belongs to this connection, never to the third-party inventory. */
final class PlayerHistory implements ExternalStorageListener {

    private static final String HISTORY = "ExternalHistory";
    private final Map<RSKey, TrackedResource> changes = new HashMap<>();
    private final RSNode node;
    private boolean dirty;

    PlayerHistory(RSNode node) {
        this.node = node;
        NBTTagList entries = node.data.getTagList(HISTORY, NBT.TAG_COMPOUND);
        for (int i = 0; i < entries.tagCount(); ++i) {
            NBTTagCompound entry = entries.getCompoundTagAt(i);
            RSKey key = RSKey.read(entry.getCompoundTag("Resource"));
            if (key != null) changes.put(key, new TrackedResource(entry.getString("By"), entry.getLong("At")));
        }
        dirty = !changes.isEmpty();
    }

    @Override
    public void beforeDetectChanges(ResourceKey resource, Actor actor) {
        if (resource instanceof RSKey key && actor instanceof RSPlayerActor player) {
            changes.put(key, new TrackedResource(player.getName(), System.currentTimeMillis()));
            dirty = true;
        }
    }

    Optional<TrackedResource> get(ResourceKey key) {
        return Optional.ofNullable(changes.get(key));
    }

    boolean needsSync(boolean changed) {
        return dirty || (changed && !changes.isEmpty());
    }

    void sync(Collection<ResourceAmount> contents) {
        Set<ResourceKey> present = new HashSet<>();
        for (ResourceAmount entry : contents) present.add(entry.resource());
        if (!changes.keySet()
            .retainAll(present) && !dirty) return;
        NBTTagList entries = new NBTTagList();
        changes.forEach((key, change) -> {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setTag("Resource", key.write());
            entry.setString("By", change.getSourceName());
            entry.setLong("At", change.getTime());
            entries.appendTag(entry);
        });
        node.data.setTag(HISTORY, entries);
        node.markDirty();
        dirty = false;
    }
}
