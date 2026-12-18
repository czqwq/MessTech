package com.MessTech.common.mixin.late;

import net.minecraft.inventory.IInventory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.container.implementations.ContainerInterfaceTerminal$InvTracker", remap = false)
public interface MixinInterfaceTracker_PatternCore {

    @Accessor("id")
    long messtech$id();

    @Accessor("numSlots")
    int messtech$numSlots();

    @Accessor("patterns")
    IInventory messtech$patterns();
}
