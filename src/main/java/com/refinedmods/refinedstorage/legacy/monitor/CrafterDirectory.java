package com.refinedmods.refinedstorage.legacy.monitor;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatAllowedCharacters;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/** Per-window handles. No coordinates, stacks or tags supplied by the client are used as transfer sources. */
final class CrafterDirectory {

    private static final int PATTERNS = 9;
    private static final int ROWS_PER_TICK = 4;
    private static final int BATCH_TARGET = 128 * 1024;
    private static final int MAX_ROW = 768 * 1024;

    private final MonitorContainer menu;
    private final RSContext context;
    private final Map<RSNode, Entry> entries = new IdentityHashMap<>();
    private final Map<Integer, Entry> handles = new HashMap<>();
    private final Queue<Entry> pending = new ArrayDeque<>();
    private int nextHandle;

    CrafterDirectory(MonitorContainer menu) {
        this.menu = menu;
        this.context = menu.context;
    }

    void update(boolean active) {
        if (!active) {
            entries.clear();
            handles.clear();
            pending.clear();
            return;
        }
        for (Entry entry : entries.values()) entry.present = false;
        Set<RSNode> busyNodes = RSCrafting.busyAutocrafters(context.node.network);
        for (RSNode node : context.node.network.autocrafters()) {
            if (!accessible(node)) continue;
            Entry entry = entries.get(node);
            if (entry == null) {
                entry = new Entry(++nextHandle, node);
                entries.put(node, entry);
                handles.put(entry.id, entry);
            }
            entry.present = true;
            boolean busy = busyNodes.contains(node);
            boolean editable = allowed(node, Permission.CONFIGURE);
            // Renaming the chain head or swapping its target does not touch the downstream crafter's revision.
            Label label = Label.of(node);
            if (entry.revision != node.revision || entry.busy != busy
                || entry.editable != editable
                || !label.equals(entry.label)) {
                entry.revision = node.revision;
                entry.busy = busy;
                entry.editable = editable;
                entry.label = label;
                enqueue(entry);
            }
        }
        Iterator<Entry> iterator = entries.values()
            .iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (entry.present) continue;
            iterator.remove();
            handles.remove(entry.id);
            enqueue(entry);
        }
    }

    private void enqueue(Entry entry) {
        if (entry.queued) return;
        entry.queued = true;
        pending.add(entry);
    }

    void flush() {
        if (pending.isEmpty()) return;
        NBTTagList rows = new NBTTagList();
        int size = 0;
        while (rows.tagCount() < ROWS_PER_TICK && size < BATCH_TARGET && !pending.isEmpty()) {
            Entry entry = pending.remove();
            entry.queued = false;
            NBTTagCompound row = new NBTTagCompound();
            row.setInteger("id", entry.id);
            if (entry.present && context.node.online() && accessible(entry.node)) {
                if (entry.node.revision != entry.revision) {
                    entry.revision = entry.node.revision;
                    entry.label = Label.of(entry.node);
                }
                entry.editable = allowed(entry.node, Permission.CONFIGURE);
                write(row, entry);
                int bytes = MonitorContainer.encodedSize(row);
                // Nine valid 128 KiB processing patterns may together exceed a single logical menu packet.
                // Send four slots first, then the other five in the same tick. Never send a partial editable row.
                if (bytes > MAX_ROW) {
                    NBTTagCompound first = new NBTTagCompound();
                    first.setInteger("id", entry.id);
                    first.setLong("revision", row.getLong("revision"));
                    for (int i = 0; i < 4; ++i) {
                        String slot = "p" + i;
                        if (!row.hasKey(slot)) continue;
                        first.setTag(slot, row.getTag(slot));
                        row.removeTag(slot);
                    }
                    menu.send("first", first);
                    row.setBoolean("split", true);
                }
                size += Math.min(bytes, MAX_ROW);
            } else {
                row.setBoolean("remove", true);
                entry.revision = Long.MIN_VALUE;
            }
            rows.appendTag(row);
        }
        NBTTagCompound payload = new NBTTagCompound();
        payload.setTag("rows", rows);
        menu.send("rows", payload);
    }

    private void write(NBTTagCompound row, Entry entry) {
        RSNode node = entry.node;
        row.setLong("revision", node.revision);
        row.setString("name", node.config.getString("name"));
        row.setInteger("priority", node.priority);
        row.setBoolean("hidden", node.config.getBoolean("hidden"));
        row.setBoolean("busy", entry.busy);
        row.setBoolean("editable", entry.editable);
        row.setInteger("dimension", node.getWorldObj().provider.dimensionId);
        row.setInteger("x", node.xCoord);
        row.setInteger("y", node.yCoord);
        row.setInteger("z", node.zCoord);
        entry.label.write(row);
        for (int i = 0; i < PATTERNS; i++) {
            RSKey pattern = RSKey.of(node.getStackInSlot(i));
            if (pattern != null) row.setTag("p" + i, menu.preview(pattern, 129 * 1024));
        }
    }

    private record Label(String inherited, Item machine, int meta) {

        private static final Label EMPTY = new Label("", null, 0);

        static Label of(RSNode node) {
            if (!node.config.getString("name")
                .isEmpty()) return EMPTY;
            RSNode head = RSCrafting.head(node);
            if (head == null) return EMPTY;
            String inherited = head.config.getString("name");
            if (!inherited.isEmpty()) return new Label(inherited, null, 0);
            TileEntity target = head.target();
            if (target == null || target.isInvalid()) return EMPTY;
            // The host block metadata on a GT machine is its casing. Its item damage is the MTE id.
            int meta = target instanceof IGregTechTileEntity gt ? gt.getMetaTileID() : target.getBlockMetadata();
            return new Label("", Item.getItemFromBlock(target.getBlockType()), meta);
        }

        void write(NBTTagCompound row) {
            if (!inherited.isEmpty()) row.setString("inherited", inherited);
            if (machine == null) return;
            RSKey key = RSKey.of(new ItemStack(machine, 1, meta));
            if (key != null) row.setTag("machine", key.write());
        }
    }

    private boolean accessible(RSNode node) {
        return node.network == context.node.network && node.online()
            && RSNode.at(node.getWorldObj(), node.xCoord, node.yCoord, node.zCoord) == node
            && node.allows(context.player, Permission.OPEN);
    }

    private boolean allowed(RSNode node, Permission permission) {
        return context.allows(permission) && node.allows(context.player, permission);
    }

    void action(String action, NBTTagCompound payload) {
        Entry entry = handles.get(payload.getInteger("id"));
        if (entry == null || !accessible(entry.node)
            || !payload.hasKey("revision", 4)
            || entry.node.revision != payload.getLong("revision")) {
            menu.notifyUser("changed");
            return;
        }
        RSNode node = entry.node;
        if (!allowed(node, Permission.CONFIGURE)) {
            menu.notifyUser("denied");
            return;
        }
        switch (action) {
            case "edit" -> {
                if (!payload.hasKey("priority", 3) || !payload.hasKey("name", 8)) return;
                String name = payload.getString("name")
                    .trim();
                if (name.length() > 32 || !name.equals(ChatAllowedCharacters.filerAllowedCharacters(name))
                    || name.chars()
                        .anyMatch(Character::isISOControl))
                    return;
                node.config.setString("name", name);
                node.priority = payload.getInteger("priority");
                node.changed();
            }
            case "hide" -> {
                node.config.setBoolean("hidden", !node.config.getBoolean("hidden"));
                node.changed();
            }
            case "pattern", "quick" -> move(node, payload, action.equals("quick"));
            default -> {}
        }
    }

    private void move(RSNode node, NBTTagCompound payload, boolean quick) {
        int index = payload.getInteger("slot");
        if (!payload.hasKey("slot", 3) || index < 0 || index >= PATTERNS) return;
        InventoryPlayer inventory = context.player.inventory;
        ItemStack stored = node.getStackInSlot(index);
        ItemStack carried = inventory.getItemStack();
        Slot source = null;
        if (quick) {
            int playerSlot = payload.getInteger("from");
            if (stored != null || carried != null
                || !payload.hasKey("from", 3)
                || playerSlot < 0
                || playerSlot >= menu.inventorySlots.size()) return;
            source = menu.getSlot(playerSlot);
            if (source.inventory != inventory || !source.canTakeStack(context.player) || context.locked(source)) return;
            carried = source.getStack();
        }
        if (carried == null && stored == null) return;
        if (!MonitorContainer.fitsVanilla(stored) || !MonitorContainer.fitsVanilla(carried)) {
            menu.notifyUser("oversized");
            return;
        }
        String carriedId = carried == null ? "" : String.valueOf(RSPattern.id(carried));
        if (!carriedId.equals(payload.getString("pattern"))) {
            menu.notifyUser("changed");
            return;
        }
        if (stored != null && !allowed(node, Permission.EXTRACT)
            || carried != null && !allowed(node, Permission.INSERT)) {
            menu.notifyUser("denied");
            return;
        }
        if (carried != null
            && (carried.stackSize != 1 || !RSPattern.encoded(carried) || !node.isItemValidForSlot(index, carried))) {
            menu.notifyUser("invalid");
            return;
        }
        // A direct empty slot avoids InventoryPlayer's creative overflow behavior on a full inventory.
        int destination = -1;
        if (!quick && payload.getBoolean("shift")) {
            if (carried != null || stored == null) return;
            destination = inventory.getFirstEmptyStack();
            if (destination < 0) {
                menu.notifyUser("full");
                return;
            }
        }
        node.setInventorySlotContents(index, carried);
        if (source != null) source.putStack(null);
        else if (destination >= 0) inventory.setInventorySlotContents(destination, stored);
        else inventory.setItemStack(stored);
        inventory.markDirty();
    }

    private static final class Entry {

        private final int id;
        private final RSNode node;
        private Label label = Label.EMPTY;
        private long revision = Long.MIN_VALUE;
        private boolean busy;
        private boolean editable;
        private boolean present;
        private boolean queued;

        private Entry(int id, RSNode node) {
            this.id = id;
            this.node = node;
        }
    }
}
