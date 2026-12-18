package com.colossalchest2.api;

import net.minecraft.item.ItemStack;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;

import com.colossalchest2.ColossalChests.Tier;
import com.colossalchest2.api.upgrade.ChestUpgrade;

/** Live server-side view. Insertions respect filters, locks and void upgrades. */
public interface IChest extends IChestContents {

    World getLevel();

    ChunkCoordinates getCorePos();

    Tier getChestMaterial();

    int getChestSize();

    boolean isFormed();

    long insert(ItemStack type, long amount, boolean simulate);

    long extract(ItemStack type, long amount, boolean simulate);

    int getUpgradeCount(ChestUpgrade upgrade);
}
