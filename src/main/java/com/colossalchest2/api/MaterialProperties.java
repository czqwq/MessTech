package com.colossalchest2.api;

import java.util.Map;
import java.util.Optional;

import net.minecraft.util.ResourceLocation;

public record MaterialProperties(int upgradeSlots, int maxSize, boolean blastResistant,
    Map<ResourceLocation, Integer> upgradeLimits, Optional<ResourceLocation> after) {

    public static final MaterialProperties DEFAULT = new MaterialProperties(1, 3, false, Map.of(), Optional.empty());
}
