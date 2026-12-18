package com.colossalchest2.api.upgrade;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import com.colossalchest2.ChestItem;
import com.colossalchest2.ColossalChests;
import com.colossalchest2.ColossalChests.Tier;
import com.colossalchest2.api.IChest;
import com.colossalchest2.api.IChestContents;
import com.colossalchest2.api.UpgradeProperties;
import com.colossalchest2.config.ChestTables;

/** Addons register a subclass during Forge pre-initialization. All callbacks run on the server. */
public class ChestUpgrade {

    private final ResourceLocation id;
    public ChestItem item;

    public ChestUpgrade(ResourceLocation id) {
        this.id = id;
    }

    public ResourceLocation getId() {
        return id;
    }

    public UpgradeProperties getProperties() {
        return ChestTables.local()
            .getUpgrade(id);
    }

    public int limit(Tier tier) {
        int limit = ChestTables.local()
            .getMaxUpgradeCount(id, tier.id);
        if (getExtraSlots(1) > 0) {
            int n = 0;
            while (n < limit && (long) ColossalChests.baseSlots + getExtraSlots(n + 1) <= ColossalChests.maxSlots) n++;
            return n;
        }
        return limit;
    }

    public void applyProfile(ICapacityModifiers modifiers, int count) {}

    public int getExtraSlots(int count) {
        return 0;
    }

    public List<Integer> getRemovalProblems(IChestContents contents) {
        return List.of();
    }

    public boolean canInsert(IChest chest, ItemStack type, int count) {
        return true;
    }

    public void tick(IChest chest, int count) {}
}
