package com.refinedmods.refinedstorage.legacy.craft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.status.TaskStatus;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskImpl;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskPlan;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskSnapshot;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSPlayerActor;

/** Server-thread entry points for the grid, automation upgrades, autocrafters, relays and crafting monitor. */
public final class RSCrafting {

    private static final Map<RSNode, CraftQueue> OPEN = new IdentityHashMap<>();

    private RSCrafting() {}

    public static Collection<RSKey> outputs(RSNetwork network) {
        if (network == null || !network.online()) return Collections.emptySet();
        return CraftCatalog.get(network)
            .outputs();
    }

    private static boolean valid(RSNode node, RSKey key, long amount) {
        return node != null && node.online() && key != null && amount > 0 && amount <= Integer.MAX_VALUE;
    }

    public static Preview preview(RSNode anchor, RSKey key, long amount) {
        if (!valid(anchor, key, amount)) return CraftPlanner.UNAVAILABLE;
        RSNetwork network = anchor.network;
        return CraftPlanner.preview(CraftCatalog.get(network), network.storage(), key, amount);
    }

    public static boolean request(RSNode anchor, RSKey key, long amount, EntityPlayer player) {
        if (!valid(anchor, key, amount) || !anchor.allows(player, Permission.CRAFT)) return false;
        return start(anchor, key, amount, RSPlayerActor.of(player));
    }

    /** Automation supplies the shortage after considering the actual target stock. Coalesce pending requests. */
    public static boolean ensure(RSNode anchor, RSKey key, long missing) {
        if (!valid(anchor, key, missing) || !RSAccess.authorizes(anchor, anchor.owner, Permission.CRAFT)) return false;
        for (CraftQueue queue : OPEN.values()) {
            if (!queue.attached(anchor.network)) continue;
            for (CraftJob job : queue.jobs.values()) {
                if (!job.cancelled() && key.equals(job.task.getResource())) return true;
            }
        }
        return start(anchor, key, missing, Actor.EMPTY);
    }

    private static boolean start(RSNode anchor, RSKey key, long amount, Actor actor) {
        RSNetwork network = anchor.network;
        CraftCatalog catalog = CraftCatalog.get(network);
        TaskPlan plan = CraftPlanner.plan(catalog, network.storage(), key, amount);
        if (plan == null) return false;
        RSNode host = selectHost(anchor, catalog.provider(plan.rootPattern()));
        if (host == null || !host.online() || host.data.hasKey(CraftData.RECOVERY)) return false;
        CraftJob job;
        try {
            TaskImpl task = new TaskImpl(plan, actor, false);
            TaskSnapshot snapshot = task.createSnapshot();
            // The codec checks the full pattern and resource tables before we reserve anything in the world.
            RSTaskCodec.write(snapshot);
            job = new CraftJob(task, snapshot);
        } catch (IllegalArgumentException | ArithmeticException e) {
            RefinedStorage.LOG.warn("Unable to persist requested crafting plan for {}", key, e);
            return false;
        }
        CraftQueue queue = queue(host, true);
        if (queue == null) return false;
        queue.attach();
        boolean reserved = queue.reserve(job, catalog);
        closeIfEmpty(queue);
        return reserved;
    }

    private static RSNode selectHost(RSNode anchor, RSNode provider) {
        if (provider == null) return null;
        if (provider.network == anchor.network) return provider;
        // A relay exposes a remote provider to a different root storage. Keep its tasks on the requesting
        // network, even when it receives all its energy through the relay and has no controller of its own.
        for (RSNode node : anchor.network.controllers()) {
            if (node.online()) return node;
        }
        for (RSNode node : anchor.network.autocrafters()) {
            if (node.online()) return node;
        }
        return anchor;
    }

    public static List<TaskStatus> status(RSNetwork network) {
        List<TaskStatus> result = new ArrayList<>();
        for (CraftQueue queue : OPEN.values()) {
            if (!queue.attached(network)) continue;
            for (CraftJob job : queue.jobs.values()) result.add(job.task.getStatus());
        }
        return result;
    }

    public static String actor(RSNetwork network, TaskId id) {
        for (CraftQueue queue : OPEN.values()) {
            if (!queue.attached(network)) continue;
            CraftJob job = queue.jobs.get(id);
            if (job != null && job.task.getActor() != Actor.EMPTY) return job.task.getActor()
                .getName();
        }
        return null;
    }

    public static boolean cancel(RSNode anchor, TaskId id, EntityPlayer player) {
        return id != null && cancelMatching(anchor, id, player) > 0;
    }

    public static int cancelAll(RSNode anchor, EntityPlayer player) {
        return cancelMatching(anchor, null, player);
    }

    private static int cancelMatching(RSNode anchor, TaskId id, EntityPlayer player) {
        if (anchor == null || !anchor.online() || !anchor.allows(player, Permission.CANCEL)) return 0;
        int count = 0;
        for (CraftQueue queue : OPEN.values()) {
            if (queue.attached(anchor.network)) count += queue.cancel(id);
        }
        return count;
    }

    public static boolean busy(RSNode node) {
        if (node == null) return false;
        if (node.data.hasKey(CraftData.HANDLE) || node.data.hasKey(CraftData.RECOVERY)) return true;
        return node.is("autocrafter") && node.online() && busyAutocrafters(node.network).contains(node);
    }

    public static Set<RSNode> busyAutocrafters(RSNetwork network) {
        if (network == null) return Collections.emptySet();
        Set<RSNode> busy = Collections.newSetFromMap(new IdentityHashMap<>());
        for (RSNode node : network.autocrafters()) {
            if (node.data.hasKey(CraftData.HANDLE) || node.data.hasKey(CraftData.RECOVERY)) busy.add(node);
        }
        for (CraftQueue queue : OPEN.values()) {
            RSNetwork source = queue.node.network;
            if (!queue.attached(source) || source != network && !RSRelay.craftingInputs(source)
                .contains(network)) continue;
            CraftCatalog catalog = CraftCatalog.get(source);
            for (CraftJob job : queue.jobs.values()) job.collectBusy(busy, network, catalog);
        }
        return busy;
    }

    public static RSNode head(RSNode node) {
        return node == null || !node.is("autocrafter") ? null : CraftMachines.head(node);
    }

    public static boolean locked(RSNode node) {
        return CraftMachines.locked(head(node));
    }

    public static void unlock(RSNode node) {
        CraftMachines.unlock(head(node));
    }

    public static boolean host(RSNode node) {
        return node.is("autocrafter") || RSContent.isController(node.id)
            || node.data.hasKey(CraftData.HANDLE)
            || node.data.hasKey(CraftData.RECOVERY);
    }

    public static void changed(RSNode node) {
        CraftCatalog.invalidate(node);
    }

    private static CraftQueue queue(RSNode node, boolean create) {
        CraftQueue open = OPEN.get(node);
        if (open != null) return open;
        if (!create && !node.data.hasKey(CraftData.HANDLE)) return null;
        CraftData data = CraftData.get(node.getWorldObj());
        if (data == null) return null;
        open = data.open(node, create);
        if (open != null) OPEN.put(node, open);
        return open;
    }

    public static void attach(RSNode node) {
        if (node.is("autocrafter")) CraftMachines.id(node);
        CraftQueue queue = queue(node, false);
        if (queue != null) queue.attach();
    }

    public static void detach(RSNode node) {
        CraftQueue queue = OPEN.get(node);
        if (queue != null) queue.detach();
        CraftCatalog.invalidate(node);
    }

    public static void tick(RSNode node) {
        if (node.data.hasKey(CraftData.RECOVERY)) CraftData.recover(node);
        if (node.is("autocrafter")) CraftMachines.tick(node);
        if (!node.online() || !node.data.hasKey(CraftData.HANDLE)) return;
        CraftQueue queue = queue(node, false);
        if (queue == null) return;
        queue.attach();
        // All five speed levels have even dispatch intervals. Skip work on intervening ticks.
        if ((RSNetworks.ticks() & 1) == 0) queue.tick();
        closeIfEmpty(queue);
    }

    private static void closeIfEmpty(CraftQueue queue) {
        if (!queue.empty()) return;
        OPEN.remove(queue.node);
        queue.data.close(queue, false);
    }

    public static void save(RSNode node) {
        if (node.getWorldObj() == null || node.getWorldObj().isRemote) return;
        CraftQueue queue = OPEN.get(node);
        if (queue != null) queue.flush();
    }

    public static void remove(RSNode node) {
        detach(node);
        CraftCatalog.remove(node);
        CraftMachines.remove(node);
        CraftQueue queue = OPEN.remove(node);
        if (queue != null) queue.data.close(queue, false);
    }

    public static void broken(RSNode node) {
        CraftQueue queue = queue(node, false);
        if (queue != null) {
            queue.broken();
            OPEN.remove(node);
            queue.data.close(queue, true);
        }
    }

    public static void readDrop(RSNode node, ItemStack stack) {
        if (node.getWorldObj() != null && !node.getWorldObj().isRemote) CraftData.readDrop(node, stack);
    }

    public static void writeDrop(RSNode node, ItemStack stack) {
        CraftData.writeDrop(node, stack);
    }

    public static void clear() {
        for (CraftQueue queue : OPEN.values()) queue.data.close(queue, false);
        OPEN.clear();
        CraftCatalog.clear();
        CraftMachines.clear();
    }
}
