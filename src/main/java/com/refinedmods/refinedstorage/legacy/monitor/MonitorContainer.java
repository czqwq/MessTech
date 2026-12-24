package com.refinedmods.refinedstorage.legacy.monitor;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** The two monitor variants share a task view. Only the manager may change a remote pattern inventory. */
public final class MonitorContainer extends RSContainer {

    static final int SIDEBAR = 21;
    static final int INVENTORY_Y = 19 + 6 * 18 + 17;

    final boolean manager;
    final Map<Integer, NBTTagCompound> machines = new LinkedHashMap<>();
    NBTTagCompound state = new NBTTagCompound();
    int generation;
    long serverOffset;
    String notice = "";
    int noticeTicks;

    private final CrafterDirectory directory;
    private final MonitorTasks tasks;
    private long nextUpdate;
    private NBTTagCompound sent;
    private NBTTagCompound first;

    public MonitorContainer(RSContext context) {
        super(context);
        manager = "autocrafter_manager".equals(context.id);
        directory = manager ? new CrafterDirectory(this) : null;
        tasks = manager ? null : new MonitorTasks(this);
        // NetHandlerPlayServer also needs the held stack's slot when opening a wireless monitor.
        if (manager) addPlayerSlots(SIDEBAR + 8, INVENTORY_Y);
        else addPlayerSlots(-10000, -10000);
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (context.player.worldObj.isRemote || !context.valid()
            || windowId == 0
            || context.player.openContainer != this) return;
        long now = context.player.worldObj.getTotalWorldTime();
        if (now >= nextUpdate) {
            nextUpdate = now + (manager ? 10 : 5);
            RSNode node = context.node;
            boolean active = online() && context.allows(Permission.OPEN);
            NBTTagCompound update = new NBTTagCompound();
            update.setBoolean("active", active);
            update.setInteger("redstone", node.redstone);
            update.setBoolean("configure", !context.wireless && context.allows(Permission.CONFIGURE));
            if (manager) {
                directory.update(active);
            } else if (active && canViewTasks()) {
                tasks.update(update);
            } else {
                tasks.reset();
                update.setBoolean("denied", active);
            }
            if (!update.equals(sent)) {
                sent = update;
                NBTTagCompound packet = (NBTTagCompound) update.copy();
                packet.setLong("now", System.currentTimeMillis());
                send("view", packet);
            }
        }
        if (manager) directory.flush();
    }

    @Override
    public void action(EntityPlayer player, String action, NBTTagCompound payload) {
        if (player != context.player || !context.valid() || !context.allows(Permission.OPEN)) return;
        RSNode node = context.node;
        if ("redstone".equals(action)) {
            if (context.wireless || !context.allows(Permission.CONFIGURE)) return;
            node.redstone = (node.redstone + 1) % 3;
            node.changed();
        } else if (online()) {
            if (manager) directory.action(action, payload);
            else if (canViewTasks()) tasks.action(action, payload);
            else notifyUser("denied");
        }
        nextUpdate = 0;
    }

    // RS2 has a single autocrafting permission. Here a player may have cancellation rights only.
    private boolean canViewTasks() {
        return context.allows(Permission.CRAFT) || context.allows(Permission.CANCEL);
    }

    private boolean online() {
        if (!context.wireless) return context.node.online();
        return context.node.network != null && context.node.network.online() && context.charge(1, true);
    }

    @Override
    public void receive(String action, NBTTagCompound payload) {
        if ("view".equals(action)) {
            serverOffset = payload.getLong("now") - System.currentTimeMillis();
            state = payload;
            if (manager && !payload.getBoolean("active")) {
                machines.clear();
                first = null;
                generation++;
            }
        } else if ("first".equals(action) && manager) {
            first = payload;
        } else if ("rows".equals(action) && manager) {
            NBTTagList rows = payload.getTagList("rows", 10);
            for (int i = 0; i < rows.tagCount(); ++i) {
                NBTTagCompound row = rows.getCompoundTagAt(i);
                int id = row.getInteger("id");
                if (row.getBoolean("split")) {
                    if (first == null || first.getInteger("id") != id
                        || first.getLong("revision") != row.getLong("revision")) continue;
                    for (int slot = 0; slot < 4; slot++) {
                        String key = "p" + slot;
                        if (first.hasKey(key)) row.setTag(key, first.getTag(key));
                    }
                    first = null;
                }
                if (row.getBoolean("remove")) machines.remove(id);
                else machines.put(id, row);
            }
            generation++;
        } else if ("notice".equals(action)) {
            notice = payload.getString("key");
            noticeTicks = 50;
        }
    }

    // The manager's nine-wide rows are virtual. They never participate in vanilla drag, double-click or
    // shift-click prediction, which could target a different machine after a filter or topology change.
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        return null;
    }

    void notifyUser(String key) {
        NBTTagCompound message = new NBTTagCompound();
        message.setString("key", key);
        send("notice", message);
    }

    // Bound a single preview without touching the actual inventory. Only the server holds transferable stacks.
    NBTTagCompound preview(RSKey key) {
        return preview(key, 16384);
    }

    NBTTagCompound preview(RSKey key, int limit) {
        NBTTagCompound icon = key.write();
        if (encodedSize(icon) > limit) {
            icon.removeTag("tag");
            icon.setBoolean("abridged", true);
        }
        return icon;
    }
}
