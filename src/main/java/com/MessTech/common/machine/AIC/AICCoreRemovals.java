package com.MessTech.common.machine.AIC;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

/** Controllers can be dismantled while their anchors are unloaded. Never load the far chunk just to remove a tile. */
public final class AICCoreRemovals extends WorldSavedData {

    private static final String NAME = "MessTech_AICCoreRemovals";
    private final Map<Long, Long> owners = new HashMap<>();

    public AICCoreRemovals(String name) {
        super(name);
    }

    static AICCoreRemovals get(World world) {
        if (world.perWorldStorage.loadData(AICCoreRemovals.class, NAME) instanceof AICCoreRemovals data) return data;
        AICCoreRemovals data = new AICCoreRemovals(NAME);
        world.perWorldStorage.setData(NAME, data);
        return data;
    }

    void schedule(long anchor, long owner) {
        owners.put(anchor, owner);
        markDirty();
    }

    boolean consume(long anchor, long owner) {
        if (!owners.remove(anchor, owner)) return false;
        markDirty();
        return true;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        owners.clear();
        NBTTagList list = tag.getTagList("anchors", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound row = list.getCompoundTagAt(i);
            owners.put(row.getLong("anchor"), row.getLong("owner"));
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        owners.forEach((anchor, owner) -> {
            NBTTagCompound row = new NBTTagCompound();
            row.setLong("anchor", anchor);
            row.setLong("owner", owner);
            list.appendTag(row);
        });
        tag.setTag("anchors", list);
    }
}
