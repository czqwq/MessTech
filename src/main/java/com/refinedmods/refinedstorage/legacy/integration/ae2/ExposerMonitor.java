package com.refinedmods.refinedstorage.legacy.integration.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import com.mojang.authlib.GameProfile;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.StorageFilter;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.IMEMonitorHandlerReceiver;
import appeng.api.storage.IStorageBusMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStackType;
import appeng.api.storage.data.IItemList;

/** Per-bus view. AE can retain it across power loss, security edits and RS graph splits. */
final class ExposerMonitor implements IStorageBusMonitor<IAEItemStack> {

    private final Exposer bridge;
    private final RSNode node;
    private final ExposerIndex index = new ExposerIndex();
    private final Map<IMEMonitorHandlerReceiver<IAEItemStack>, Object> listeners = new HashMap<>();
    private BaseActionSource source;
    private StorageFilter filter = StorageFilter.EXTRACTABLE_ONLY;
    private UUID owner;
    private int ownerId;
    private boolean subscribed;

    ExposerMonitor(Exposer bridge, RSNode node, BaseActionSource source) {
        this.bridge = bridge;
        this.node = node;
        this.source = source;
    }

    RootStorage storage() {
        return node.online() && node.is("exposer") && node.enabled() ? node.network.storage() : null;
    }

    IGrid connectedGrid(boolean insert) {
        if (storage() == null || !(source instanceof MachineSource machine) || machine.via == null) return null;
        IGridNode bus = machine.via.getActionableNode();
        if (bus == null || !bus.isActive() || bus.getGrid() == null) return null;
        int access = node.config.getInteger("access");
        if (access != 0 && access != (insert ? 1 : 2)) return null;
        if (subscribed && !listening(insert)) return null;
        if (RSAccess.secured(node)) {
            if (!RSAccess.authorizes(node, node.owner, Permission.OPEN)
                || !RSAccess.authorizes(node, node.owner, insert ? Permission.INSERT : Permission.EXTRACT)
                || !ownedByPlacer(bus)) return null;
        }
        return bus.getGrid();
    }

    // As with an ME subnet, identify a secured grid by its security owner and an unsecured grid by the bus.
    // Looking up the recorded UUID, rather than a live EntityPlayer, also works when the owner logs out.
    private boolean ownedByPlacer(IGridNode bus) {
        if (node.owner == null || node.ownerName.isEmpty()) return false;
        if (!node.owner.equals(owner)) {
            ownerId = bridge.players.getID(new GameProfile(node.owner, node.ownerName));
            owner = node.owner;
        }
        if (ownerId < 0) return false;
        ISecurityGrid security = bus.getGrid()
            .getCache(ISecurityGrid.class);
        return ownerId == (security != null && security.isAvailable() ? security.getOwner() : bus.getPlayerID());
    }

    private boolean listening(boolean insert) {
        AccessRestriction required = insert ? AccessRestriction.WRITE : AccessRestriction.READ;
        for (var entry : listeners.entrySet()) {
            Object token = entry.getValue();
            if (entry.getKey()
                .isValid(token)
                && (!(token instanceof IMEInventoryHandler<?>handler) || handler.getAccess()
                    .hasPermission(required)))
                return true;
        }
        return false;
    }

    private RootStorage target(boolean insert) {
        IGrid grid = connectedGrid(insert);
        if (grid == null) return null;
        RootStorage root = node.network.storage();
        return ExposerNetwork.of(root)
            .claim(this, root, grid, insert) ? root : null;
    }

    void changed(ExposerNetwork source, RSKey key) {
        index.changed(source, key);
    }

    void invalidateIndex() {
        index.invalidate();
    }

    private Map<RSKey, Long> contents() {
        RootStorage root = target(false);
        return index.refresh(
            root,
            root == null ? 0 : node.network.topologyRevision(),
            filter == StorageFilter.EXTRACTABLE_ONLY);
    }

    @Override
    public IItemList<IAEItemStack> getAvailableItems(IItemList<IAEItemStack> out, int iteration) {
        return getAvailableItems(out, iteration, Optional.empty());
    }

    @Override
    public IItemList<IAEItemStack> getAvailableItems(IItemList<IAEItemStack> out, int iteration,
        Optional<Predicate<IAEItemStack>> predicate) {
        for (var entry : contents().entrySet()) {
            IAEItemStack item = bridge.stack(entry.getKey(), entry.getValue());
            if (item == null) continue;
            if (!predicate.isPresent() || predicate.get()
                .test(item)) out.add(item);
        }
        return out;
    }

    @Override
    public IAEItemStack getAvailableItem(IAEItemStack request, int iteration) {
        if (request == null) return null;
        long count = contents().getOrDefault(bridge.key(request), 0L);
        return count == 0 ? null
            : request.copy()
                .setStackSize(count);
    }

    @Override
    public IItemList<IAEItemStack> getStorageList() {
        return getAvailableItems(bridge.items.createList(), 0);
    }

    @Override
    public IAEItemStack injectItems(IAEItemStack input, Actionable mode, BaseActionSource src) {
        long accepted = transfer(input, mode, true);
        if (accepted == 0) return input;
        long left = input.getStackSize() - accepted;
        return left == 0 ? null
            : input.copy()
                .setStackSize(left);
    }

    @Override
    public IAEItemStack extractItems(IAEItemStack request, Actionable mode, BaseActionSource src) {
        long taken = transfer(request, mode, false);
        return taken == 0 ? null
            : request.copy()
                .setStackSize(taken);
    }

    private long transfer(IAEItemStack stack, Actionable mode, boolean insert) {
        if (stack == null || stack.getStackSize() <= 0 || mode == null) return 0;
        RootStorage root = target(insert);
        if (root == null) return 0;
        RSKey key = bridge.key(stack);
        if (key == null) return 0;
        Action action = mode == Actionable.MODULATE ? Action.EXECUTE : Action.SIMULATE;
        long before = action == Action.EXECUTE ? contents().getOrDefault(key, 0L) : 0;
        long moved = ExposerNetwork.of(root)
            .transfer(root, key, stack.getStackSize(), insert, action);
        if (moved > 0 && action == Action.EXECUTE) {
            // AE suppresses nested notifications for its own transfer. Keep prior RS deltas, even for this key.
            long delta = contents().getOrDefault(key, 0L) - before;
            if (delta != 0) {
                index.reported(key, delta);
                publish(Collections.singletonMap(key, delta));
            }
        }
        return moved;
    }

    @Override
    public TickRateModulation onTick() {
        contents();
        Map<RSKey, Long> changes = index.drain();
        if (changes.isEmpty()) return TickRateModulation.SLOWER;
        publish(changes);
        return TickRateModulation.URGENT;
    }

    private void publish(Map<RSKey, Long> changes) {
        if (changes.isEmpty() || listeners.isEmpty()) return;
        List<IAEItemStack> delta = new ArrayList<>(changes.size());
        changes.forEach((key, amount) -> {
            IAEItemStack item = bridge.stack(key, amount);
            if (item != null) delta.add(item);
        });
        if (delta.isEmpty()) return;
        for (var entry : new HashMap<>(listeners).entrySet()) {
            var listener = entry.getKey();
            if (listener.isValid(entry.getValue())) listener.postChange(this, delta, source);
            else listeners.remove(listener);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addListener(IMEMonitorHandlerReceiver listener, Object token) {
        listeners.put(listener, token);
        subscribed = true;
    }

    @Override
    public void removeListener(IMEMonitorHandlerReceiver listener) {
        listeners.remove(listener);
    }

    @Override
    public void setMode(StorageFilter mode) {
        filter = mode;
    }

    @Override
    public void setActionSource(BaseActionSource source) {
        this.source = source;
    }

    @Override
    public IAEStackType<?> getStackType() {
        return bridge.items;
    }

    @Override
    public AccessRestriction getAccess() {
        // MEInventoryHandler caches this capability on attachment. Check live rights on every operation.
        return AccessRestriction.READ_WRITE;
    }

    @Override
    public boolean isPrioritized(IAEItemStack input) {
        return false;
    }

    @Override
    public boolean canAccept(IAEItemStack input) {
        if (input == null || input.getStackSize() <= 0) return false;
        RootStorage root = target(true);
        return root != null && ExposerNetwork.of(root)
            .transfer(root, bridge.key(input), 1, true, Action.SIMULATE) > 0;
    }

    @Override
    public int getPriority() {
        return 0;
    }

    @Override
    public int getSlot() {
        return 0;
    }

    @Override
    public boolean validForPass(int pass) {
        return true;
    }
}
