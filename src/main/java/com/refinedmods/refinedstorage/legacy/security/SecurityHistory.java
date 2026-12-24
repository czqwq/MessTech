package com.refinedmods.refinedstorage.legacy.security;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;
import com.refinedmods.refinedstorage.legacy.security.SecurityData.Account;
import com.refinedmods.refinedstorage.legacy.security.SecurityData.Reference;

/**
 * A cable across an unloaded chunk can split the graph even while the manager itself is still loaded. Remember
 * which managers protected each member on the last complete route. Missing managers cannot be overridden by
 * attaching a fresh manager. Dismantling a manager retires its identity for every branch, including unloaded ones.
 */
final class SecurityHistory {

    private static final String GUARDS = "SecurityGuards";
    private static final Map<RSNetwork, SecurityHistory> HISTORIES = new WeakHashMap<>();
    private static final Map<RSNetwork, SecurityHistory> PENDING = new WeakHashMap<>();

    private final Set<Reference> attached = new LinkedHashSet<>();
    private final Set<Reference> detached = new LinkedHashSet<>();
    private final SecurityData data;
    private List<Account> records;
    private boolean missing;
    private long revision;

    private SecurityHistory(SecurityData data) {
        this.data = data;
    }

    static void clear() {
        HISTORIES.clear();
        PENDING.clear();
    }

    static void update(RSNetwork network, boolean includeRelays) {
        HISTORIES.remove(network);
        PENDING.remove(network);
        if (network.nodes()
            .isEmpty()) return;
        World world = network.nodes()
            .iterator()
            .next()
            .getWorldObj();
        if (world == null || world.isRemote) return;
        if (!includeRelays && network.securityManagers()
            .isEmpty()) {
            boolean guarded = false;
            for (RSNode node : network.nodes()) {
                if (node.data.hasKey(GUARDS)) {
                    guarded = true;
                    break;
                }
            }
            if (!guarded) return;
        }
        SecurityData data = SecurityData.get(world);
        SecurityHistory history = new SecurityHistory(data);
        if (data != null) {
            for (RSNode manager : network.securityManagers()) {
                if (manager.owner != null) history.attached.add(data.update(manager));
            }
        }
        if (includeRelays) {
            for (RSNetwork source : RSRelay.securityInputs(network)) {
                SecurityHistory upstream = HISTORIES.get(source);
                if (upstream == null) continue;
                history.attached.addAll(upstream.attached);
                history.attached.addAll(upstream.detached);
            }
        }
        for (RSNode node : network.nodes()) history.remember(node, false);
        PENDING.put(network, history);
        if (!history.attached.isEmpty() || !history.detached.isEmpty()) HISTORIES.put(network, history);
    }

    static void commit() {
        PENDING.forEach((network, history) -> { for (RSNode node : network.nodes()) history.remember(node, true); });
        PENDING.clear();
    }

    private void remember(RSNode node, boolean persist) {
        Set<Reference> previous = read(node);
        // Do not permanently propagate stale guards onto members that were never on the protected side.
        Set<Reference> current = new LinkedHashSet<>(attached);
        for (Reference ref : previous) {
            if (attached.contains(ref) || (data != null && data.retired(ref))) continue;
            current.add(ref);
            detached.add(ref);
        }
        if (persist && !previous.equals(current)) write(node, current);
    }

    private static Set<Reference> read(RSNode node) {
        Set<Reference> references = new LinkedHashSet<>();
        NBTTagList list = node.data.getTagList(GUARDS, NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); ++i) references.add(Reference.read(list.getCompoundTagAt(i)));
        return references;
    }

    private static void write(RSNode node, Set<Reference> references) {
        if (references.isEmpty()) {
            node.data.removeTag(GUARDS);
        } else {
            NBTTagList list = new NBTTagList();
            for (Reference ref : references) list.appendTag(ref.write());
            node.data.setTag(GUARDS, list);
        }
        node.markDirty();
    }

    static boolean guarded(RSNetwork network) {
        SecurityHistory history = HISTORIES.get(network);
        if (history == null || history.detached.isEmpty()) return false;
        history.refresh();
        return !history.detached.isEmpty();
    }

    /** A stable list identity lets the live policy snapshot expire on a remote card change or branch release. */
    static List<Account> detachedAccounts(RSNetwork network) {
        SecurityHistory history = HISTORIES.get(network);
        if (history == null || history.detached.isEmpty()) return Collections.emptyList();
        history.refresh();
        // Do not let a newly attached manager override a missing or damaged security registry.
        return history.missing ? null : history.records;
    }

    private void refresh() {
        if (records != null && (data == null || revision == data.revision())) return;
        if (data != null) {
            detached.removeIf(data::retired);
            revision = data.revision();
        }
        missing = false;
        List<Account> resolved = new ArrayList<>(detached.size());
        for (Reference ref : detached) {
            Account record = data == null ? null : data.resolve(ref);
            if (record != null) resolved.add(record);
            else missing = true;
        }
        records = resolved.isEmpty() ? Collections.emptyList() : Collections.unmodifiableList(resolved);
    }

    /** Explicitly sever only the caller's own missing links. Still-connected managers are never affected. */
    static boolean release(RSNetwork network, EntityPlayer player) {
        if (network == null || !guarded(network)) return false;
        SecurityHistory history = HISTORIES.get(network);
        Set<Reference> released = new HashSet<>();
        for (Reference ref : history.detached) {
            if (player.getUniqueID()
                .equals(ref.owner())) released.add(ref);
        }
        if (released.isEmpty()) return false;
        for (RSNode node : network.nodes()) {
            Set<Reference> previous = read(node);
            if (previous.removeAll(released)) write(node, previous);
        }
        history.detached.removeAll(released);
        history.records = null;
        return true;
    }
}
