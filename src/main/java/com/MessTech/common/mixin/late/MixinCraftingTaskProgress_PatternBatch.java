package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.me.cluster.implementations.CraftingCPUCluster;

@Mixin(value = CraftingCPUCluster.TaskProgress.class, remap = false)
public interface MixinCraftingTaskProgress_PatternBatch {

    @Accessor("value")
    long messtech$getRemaining();

    @Accessor("value")
    void messtech$setRemaining(long value);
}
