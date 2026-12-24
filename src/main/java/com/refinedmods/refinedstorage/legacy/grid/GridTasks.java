package com.refinedmods.refinedstorage.legacy.grid;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Progress is keyed by the same per-menu ids as stock. Never send a second copy of item NBT. */
final class GridTasks {

    private int lastTick = -10;
    private NBTTagCompound previous;

    void update(GridContainer menu, GridStream stream) {
        RSContext context = menu.context;
        if (menu.portable || menu.monitor || context.player.ticksExisted - lastTick < 10) return;
        lastTick = context.player.ticksExisted;
        Map<Integer, Progress> progress = new LinkedHashMap<>();
        if (context.node.network != null && context.storage() != null
            && (context.allows(Permission.CRAFT) || context.allows(Permission.CANCEL))) {
            RSCrafting.running(context.node.network)
                .forEach((task, percent) -> {
                    if (!(task.resource() instanceof RSKey key)) return;
                    int id = stream.visibleId(key);
                    if (id <= 0 || progress.size() >= GridContainer.COLUMNS && !progress.containsKey(id)) return;
                    progress.computeIfAbsent(id, ignored -> new Progress())
                        .add(task.amount(), percent);
                });
        }
        if (progress.isEmpty() && previous == null) return;
        NBTTagCompound packet = new NBTTagCompound();
        NBTTagList list = new NBTTagList();
        progress.forEach((id, status) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setInteger("id", id);
            row.setInteger("percent", status.percent());
            list.appendTag(row);
        });
        packet.setTag("tasks", list);
        if (!packet.equals(previous)) menu.send("tasks", packet);
        previous = progress.isEmpty() ? null : packet;
    }

    static final class Progress {

        private double total;
        private double done;

        void add(long count, double fraction) {
            if (count <= 0 || !Double.isFinite(fraction)) return;
            total += count;
            done += Math.min(1, Math.max(0, fraction)) * count;
        }

        int percent() {
            return total == 0 ? 0 : (int) Math.floor(done / total * 100);
        }
    }
}
