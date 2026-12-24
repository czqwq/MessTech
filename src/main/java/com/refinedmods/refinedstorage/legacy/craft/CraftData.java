package com.refinedmods.refinedstorage.legacy.craft;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.autocrafting.task.ExternalPatternSinkId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

/**
 * Task snapshots can exceed the chunk record limit, especially on networks with many nested processing patterns.
 * The chunk holds only a server-generated handle. Loaded queues are serialized lazily at save or unload.
 */
public final class CraftData extends WorldSavedData {

    static final String HANDLE = "CraftQueue";
    static final String RECOVERY = "CraftRecovery";
    private static final String NAME = "refinedstorage_autocrafting";
    private static final int VERSION = 1;
    private final Map<String, NBTTagCompound> records = new HashMap<>();
    private final Map<String, CraftQueue> mounted = new HashMap<>();
    private boolean readable;

    public CraftData(String name) {
        super(name);
    }

    static CraftData get(World world) {
        if (world == null || world.isRemote || world.mapStorage == null) return null;
        CraftData data = (CraftData) world.mapStorage.loadData(CraftData.class, NAME);
        if (data == null) {
            data = new CraftData(NAME);
            data.readable = true;
            world.mapStorage.setData(NAME, data);
        }
        return data.readable ? data : null;
    }

    CraftQueue open(RSNode node, boolean create) {
        String handle = node.data.getString(HANDLE);
        NBTTagCompound entry;
        if (handle.isEmpty()) {
            if (!create || node.data.hasKey(RECOVERY)) return null;
            handle = UUID.randomUUID()
                .toString();
            entry = new NBTTagCompound();
            entry.setString("Block", node.id);
            entry.setString("Id", handle);
            entry.setTag("Tasks", new NBTTagList());
            records.put(handle, entry);
            bind(entry, node);
        } else {
            entry = records.get(handle);
            if (entry == null || !belongsTo(entry, node)) return null;
        }
        CraftQueue loaded = mounted.get(handle);
        if (loaded != null) return loaded.node == node ? loaded : null;
        CraftQueue queue = new CraftQueue(node, this, entry);
        mounted.put(handle, queue);
        return queue;
    }

    /**
     * A chained or remote machine can be unloaded when the owner cancels a task or receives its last outputs.
     * Check the queue that issued the lock once when the machine rejoins. Do not load its chunk or mount it.
     */
    boolean pending(String handle, TaskId task, ExternalPatternSinkId sink) {
        NBTTagCompound record = records.get(handle);
        if (record == null || record.getBoolean("Packed")) return false;
        CraftQueue loaded = mounted.get(handle);
        if (loaded != null) return loaded.pending(task, sink);
        return RSTaskCodec.pending(record.getTagList("Tasks", NBT.TAG_COMPOUND), task, sink);
    }

    /** One-time migration of older LockTask tags which did not record their queue handle. */
    String findLockQueue(TaskId task, ExternalPatternSinkId sink) {
        for (String handle : records.keySet()) {
            if (pending(handle, task, sink)) return handle;
        }
        return null;
    }

    private static boolean belongsTo(NBTTagCompound entry, RSNode node) {
        return !entry.getBoolean("Packed") && node.is(entry.getString("Block"))
            && entry.getInteger("Dim") == node.getWorldObj().provider.dimensionId
            && entry.getInteger("X") == node.xCoord
            && entry.getInteger("Y") == node.yCoord
            && entry.getInteger("Z") == node.zCoord;
    }

    private void bind(NBTTagCompound entry, RSNode node) {
        entry.removeTag("Packed");
        entry.setInteger("Dim", node.getWorldObj().provider.dimensionId);
        entry.setInteger("X", node.xCoord);
        entry.setInteger("Y", node.yCoord);
        entry.setInteger("Z", node.zCoord);
        node.data.setString(HANDLE, entry.getString("Id"));
        node.data.removeTag(RECOVERY);
        node.markDirty();
        markDirty();
    }

    void close(CraftQueue queue, boolean broken) {
        RSNode node = queue.node;
        String id = queue.entry.getString("Id");
        if (!mounted.remove(id, queue)) return;
        queue.detach();
        queue.flush();
        if (queue.empty()) {
            records.remove(id);
            node.data.removeTag(HANDLE);
        } else if (broken) {
            // Rotate the handle. A cloned chunk entry or an old dropped block must never regain access.
            records.remove(id);
            String token = UUID.randomUUID()
                .toString();
            queue.entry.setBoolean("Packed", true);
            queue.entry.setString("Id", token);
            records.put(token, queue.entry);
            node.data.removeTag(HANDLE);
            node.data.setString(RECOVERY, token);
        }
        node.markDirty();
        markDirty();
    }

    static void writeDrop(RSNode node, ItemStack stack) {
        String token = node.data.getString(RECOVERY);
        if (token.isEmpty()) return;
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setString(RECOVERY, token);
    }

    static void readDrop(RSNode node, ItemStack stack) {
        if (stack == null || !stack.hasTagCompound() || node.data.hasKey(HANDLE)) return;
        String token = stack.getTagCompound()
            .getString(RECOVERY);
        if (token.isEmpty()) return;
        // A Forge placement event can still be cancelled. Consume the recovery token only on a real tile tick.
        node.data.setString(RECOVERY, token);
        node.markDirty();
    }

    static void recover(RSNode node) {
        String token = node.data.getString(RECOVERY);
        if (token.isEmpty() || node.data.hasKey(HANDLE)) return;
        CraftData data = get(node.getWorldObj());
        if (data == null) return;
        NBTTagCompound entry = data.records.get(token);
        if (entry == null || !entry.getBoolean("Packed") || !node.is(entry.getString("Block"))) {
            node.data.removeTag(RECOVERY);
            node.markDirty();
            return;
        }
        data.records.remove(token);
        String id = UUID.randomUUID()
            .toString();
        data.records.put(id, entry);
        entry.setString("Id", id);
        data.bind(entry, node);
    }

    @Override
    public void readFromNBT(NBTTagCompound root) {
        readable = false;
        records.clear();
        if (root.getInteger("Version") != VERSION || !compoundList(root, "Queues")) {
            RefinedStorage.LOG.error("Unrecognized crafting queue save. Preserving the original file.");
            return;
        }
        NBTTagList list = root.getTagList("Queues", NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            String id = entry.getString("Id");
            if (id.isEmpty() || !compoundList(entry, "Tasks") || records.putIfAbsent(id, entry) != null) {
                RefinedStorage.LOG.error("Damaged crafting queue save. Preserving the original file.");
                return;
            }
        }
        readable = true;
    }

    private static boolean compoundList(NBTTagCompound tag, String name) {
        return tag.getTag(name) instanceof NBTTagList list
            && (list.tagCount() == 0 || list.func_150303_d() == NBT.TAG_COMPOUND);
    }

    @Override
    public void writeToNBT(NBTTagCompound root) {
        if (!readable) throw new IllegalStateException("Cannot overwrite unread Refined Storage crafting data");
        for (CraftQueue queue : mounted.values()) queue.flush();
        root.setInteger("Version", VERSION);
        NBTTagList list = new NBTTagList();
        for (NBTTagCompound record : records.values()) list.appendTag(record);
        root.setTag("Queues", list);
    }
}
