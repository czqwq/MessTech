package com.colossalchest2.api;

import java.util.Map;

import net.minecraft.util.ResourceLocation;

public record UpgradeProperties(int maxCount, Map<ResourceLocation, Integer> maxCountByMaterial, long value) {

    public static final UpgradeProperties DISABLED = new UpgradeProperties(0, Map.of(), 1);
}
