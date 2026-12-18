package com.MessTech.common.pattern;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.ToLongFunction;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

/** Unreturned arcane inputs live in the save. A dropped hatch carries only the lookup key. */
public final class ArcaneRefundData extends WorldSavedData {

    private static final String NAME = "messtech_arcane_refunds";
    private final Map<String, ArrayDeque<NBTTagCompound>> tickets = new HashMap<>();

    public ArcaneRefundData(String name) {
        super(name);
    }

    public static ArcaneRefundData get(World world) {
        ArcaneRefundData data = (ArcaneRefundData) world.mapStorage.loadData(ArcaneRefundData.class, NAME);
        if (data == null) {
            data = new ArcaneRefundData(NAME);
            world.mapStorage.setData(NAME, data);
        }
        return data;
    }

    public boolean contains(String id) {
        return tickets.containsKey(id);
    }

    /** Keep separate AE stacks so even a total above Long.MAX_VALUE does not wrap. */
    public void add(String id, NBTTagCompound stack) {
        if (stack.getLong("Cnt") <= 0) return;
        tickets.computeIfAbsent(id, ignored -> new ArrayDeque<>())
            .addLast(stack);
        markDirty();
    }

    public void move(String from, String to) {
        if (from.equals(to)) return;
        var old = tickets.remove(from);
        if (old == null) return;
        var existing = tickets.putIfAbsent(to, old);
        if (existing != null) existing.addAll(old);
        markDirty();
    }

    /** Rotate blocked types behind the others. Only the amount accepted by ME leaves the save. */
    public boolean retry(String id, int limit, ToLongFunction<NBTTagCompound> insert) {
        var queue = tickets.get(id);
        if (queue == null) return false;
        int attempts = Math.min(limit, queue.size());
        for (int i = 0; i < attempts; i++) {
            var stack = queue.getFirst();
            long before = stack.getLong("Cnt");
            long left = insert.applyAsLong((NBTTagCompound) stack.copy());
            queue.removeFirst();
            if (left > 0) queue.addLast(stack);
            if (left != before) {
                stack.setLong("Cnt", left);
                markDirty();
            }
        }
        if (!queue.isEmpty()) return true;
        tickets.remove(id);
        return false;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        tickets.clear();
        NBTTagList saved = tag.getTagList("tickets", 10);
        for (int i = 0; i < saved.tagCount(); i++) {
            var entry = saved.getCompoundTagAt(i);
            var stacks = entry.getTagList("stacks", 10);
            String id = entry.getString("id");
            if (id.isEmpty() || stacks.tagCount() == 0) continue;
            var queue = tickets.computeIfAbsent(id, ignored -> new ArrayDeque<>());
            for (int j = 0; j < stacks.tagCount(); j++) queue.addLast(stacks.getCompoundTagAt(j));
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList saved = new NBTTagList();
        tickets.forEach((id, queue) -> {
            var entry = new NBTTagCompound();
            entry.setString("id", id);
            NBTTagList stacks = new NBTTagList();
            queue.forEach(stack -> stacks.appendTag(stack.copy()));
            entry.setTag("stacks", stacks);
            saved.appendTag(entry);
        });
        tag.setTag("tickets", saved);
    }
}
