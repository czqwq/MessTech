package com.MessTech.common.potion;

import net.minecraft.entity.player.EntityPlayer;

/** Associates food-stat mutations with the player's current potion effects. */
public interface MTFoodStatsOwner {

    void messTech$setOwner(EntityPlayer player);
}
