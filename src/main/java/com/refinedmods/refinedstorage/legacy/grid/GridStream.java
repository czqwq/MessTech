package com.refinedmods.refinedstorage.legacy.grid;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.list.MutableResourceList;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.api.storage.root.RootStorageListener;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

/**
 * One server-side subscription per open grid. A session id belongs to a resource, never to its position in
 * the client's localized search results. The network supplies absolute totals so intermediate deltas may coalesce.
 */
final class GridStream implements RootStorageListener {

    private static final int CHANGES_PER_TICK = 256;
    private static final int TARGET_BYTES = 60 * 1024;
    private static final int MAX_ENTRY_BYTES = 512 * 1024;

    private final RSContext context;
    private final Map<Integer, RSKey> keys = new HashMap<>();
    private final Map<RSKey, Integer> ids = new HashMap<>();
    private final Set<RSKey> pending = new LinkedHashSet<>();
    private final Set<RSKey> craftable = new HashSet<>();
    private final Set<RSKey> carriedOutputs = new HashSet<>();
    private ItemStack[] carriedPatterns;
    private final Set<RSKey> oversized = new HashSet<>();
    private RootStorage source;
    private int nextId;
    private int tick = -1;
    private int lastPatterns;
    private boolean fresh = true;
    private int initialRemaining;
    private long energy = -1;
    private int redstone = -1;
    private boolean canConfigure;
    private RSKey monitored;

    GridStream(RSContext context) {
        this.context = context;
    }

    @Override
    public void changed(MutableResourceList.OperationResult change) {
        if (!(change.resource() instanceof RSKey key)) return;
        if (monitor() && !key.equals(monitored)) return;
        // While draining the initial FIFO, even a vanished key must keep its position until polled.
        // Later mutations can then never delay completion of a busy network's initial snapshot.
        if (!change.available() && !craftable.contains(key) && !ids.containsKey(key) && !oversized.contains(key)) {
            if (initialRemaining == 0) pending.remove(key);
            return;
        }
        pending.add(key);
    }

    void close() {
        if (source != null) source.removeListener(this);
        source = null;
        pending.clear();
        keys.clear();
        ids.clear();
        craftable.clear();
        carriedOutputs.clear();
        carriedPatterns = null;
        oversized.clear();
        initialRemaining = 0;
        fresh = true;
        // Never reuse a previous id after a disk swap, network split or reconnection.
    }

    RSKey resolve(RootStorage storage, int id) {
        RSKey key = storage != null && storage == source ? keys.get(id) : null;
        return key != null && monitor() && !key.equals(monitorTarget()) ? null : key;
    }

    boolean available(RSKey key) {
        return key != null && craftable.contains(key);
    }

    int visibleId(RSKey key) {
        return ids.getOrDefault(key, 0);
    }

    private boolean monitor() {
        return context.node.is("storage_monitor") && context.id.equals("grid");
    }

    private RSKey monitorTarget() {
        return monitor() ? context.node.filters[0] : null;
    }

    private void connect(RootStorage current) {
        close();
        source = current;
        monitored = monitorTarget();
        if (current == null) return;
        current.addListener(this);
        if (monitor()) {
            if (monitored != null) pending.add(monitored);
            return;
        }
        for (ResourceAmount amount : current.getAll()) {
            if (amount.resource() instanceof RSKey key) pending.add(key);
        }
    }

    private void refreshCrafting(int now) {
        if (source == null || context.portable || context.node.network == null || !fresh && now - lastPatterns < 20)
            return;
        lastPatterns = now;
        Collection<RSKey> outputs = RSCrafting.outputs(context.node.network);
        Set<RSKey> updated = new HashSet<>();
        if (!monitor()) updated.addAll(outputs);
        else if (monitored != null && outputs.contains(monitored)) updated.add(monitored);
        for (RSKey key : craftable) {
            if (!updated.contains(key)) pending.add(key);
        }
        for (RSKey key : updated) {
            if (craftable.add(key)) pending.add(key);
        }
        craftable.retainAll(updated);
    }

    // Display-only hints. A carried pattern never grants permission to start a task or creates a virtual source.
    private void refreshCarriedPatterns(int now) {
        if (source == null || monitor() || (!fresh && now % 5 != 0)) return;
        ItemStack[] inventory = context.player.inventory.mainInventory;
        boolean changed = carriedPatterns == null || carriedPatterns.length != inventory.length;
        if (changed) carriedPatterns = new ItemStack[inventory.length];
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = RSPattern.encoded(inventory[i]) ? inventory[i] : null;
            if (ItemStack.areItemStacksEqual(carriedPatterns[i], stack)) continue;
            carriedPatterns[i] = ItemStack.copyItemStack(stack);
            changed = true;
        }
        if (!changed) return;
        Set<RSKey> updated = new HashSet<>();
        for (ItemStack stack : carriedPatterns) {
            if (stack == null) continue;
            for (ResourceAmount output : RSPattern.outputs(stack)) {
                if (output != null && output.resource() instanceof RSKey key) updated.add(key);
            }
        }
        for (RSKey key : carriedOutputs) {
            if (!updated.contains(key) && ids.containsKey(key)) pending.add(key);
        }
        for (RSKey key : updated) {
            if (!carriedOutputs.contains(key) && ids.containsKey(key)) pending.add(key);
        }
        carriedOutputs.clear();
        carriedOutputs.addAll(updated);
    }

    void tick(GridContainer menu) {
        int now = context.player.ticksExisted;
        if (tick == now || menu.windowId <= 0) return;
        tick = now;
        RootStorage current = context.storage();
        if (source != current || !Objects.equals(monitored, monitorTarget())) connect(current);
        refreshCrafting(now);
        refreshCarriedPatterns(now);
        if (fresh) initialRemaining = pending.size();

        long power = menu.portable || context.wireless ? context.energy() : 0;
        int mode = menu.localGrid() ? context.node.redstone : -1;
        boolean configure = mode >= 0 && context.allows(Permission.CONFIGURE);
        if (!fresh && pending.isEmpty() && power == energy && mode == redstone && canConfigure == configure) return;
        energy = power;
        redstone = mode;
        canConfigure = configure;
        NBTTagCompound packet = new NBTTagCompound();
        packet.setBoolean("reset", fresh);
        packet.setBoolean("online", source != null);
        packet.setLong("energy", energy);
        packet.setLong("capacity", menu.portable || context.wireless ? context.capacity() : 0);
        packet.setInteger("redstone", canConfigure ? redstone : -1);

        NBTTagList entries = new NBTTagList();
        int bytes = 0;
        int work = 0;
        Iterator<RSKey> iterator = pending.iterator();
        while (iterator.hasNext() && work++ < CHANGES_PER_TICK && bytes < TARGET_BYTES) {
            RSKey key = iterator.next();
            iterator.remove();
            if (initialRemaining > 0) --initialRemaining;
            NBTTagCompound entry = entry(key);
            if (entry == null) continue;
            // Each packet has at most one entry above the soft byte limit, still below the transport cap.
            int size = RSContainer.encodedSize(entry);
            if (size > MAX_ENTRY_BYTES) {
                Integer id = ids.remove(key);
                if (id != null) keys.remove(id);
                oversized.add(key);
                continue;
            }
            bytes += size;
            entries.appendTag(entry);
        }
        packet.setTag("entries", entries);
        packet.setInteger("remaining", pending.size());
        packet.setBoolean("ready", initialRemaining == 0);
        packet.setInteger("oversized", oversized.size());
        RSKey target = monitorTarget();
        if (fresh && available(target) && ids.containsKey(target)) packet.setInteger("open", ids.get(target));
        menu.send("grid", packet);
        fresh = false;
    }

    private NBTTagCompound entry(RSKey key) {
        long count = source.get(key);
        boolean craft = available(key);
        if (oversized.contains(key)) {
            // The tag is part of the immutable key. A mere quantity change cannot make it fit on the wire.
            if (count <= 0 && !craft) oversized.remove(key);
            return null;
        }
        Integer id = ids.get(key);
        NBTTagCompound entry = new NBTTagCompound();
        if (count <= 0 && !craft) {
            if (id == null) return null;
            keys.remove(id);
            ids.remove(key);
        } else {
            if (id == null) {
                id = ++nextId;
                keys.put(id, key);
                ids.put(key, id);
                entry.setTag("key", key.write());
            }
            entry.setLong("n", count);
            entry.setBoolean("craft", craft);
            if (!craft && carriedOutputs.contains(key)) entry.setBoolean("carried", true);
            if (count > 0) {
                source.findTrackedResourceByActorType(key, RSPlayerActor.class)
                    .ifPresent(track -> {
                        entry.setString("who", track.getSourceName());
                        entry.setLong("time", track.getTime());
                    });
            }
        }
        entry.setInteger("id", id);
        return entry;
    }
}
