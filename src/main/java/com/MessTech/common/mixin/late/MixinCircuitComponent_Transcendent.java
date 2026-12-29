package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.items.MTTranscendentComponent;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import gregtech.common.tileentities.machines.multi.nanochip.util.CircuitComponent;

@Mixin(value = CircuitComponent.class, remap = false)
public abstract class MixinCircuitComponent_Transcendent {

    // Extend the compiler's array before GT snapshots values() for VALUES and META_IDS. This also keeps
    // Enum.valueOf (used by vacuum conveyor NBT), switch tables and the CoreMod conversion loop in sync.
    @ModifyExpressionValue(
        method = "<clinit>",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/common/tileentities/machines/multi/nanochip/util/CircuitComponent;$values()[Lgregtech/common/tileentities/machines/multi/nanochip/util/CircuitComponent;"),
        require = 1)
    private static CircuitComponent[] messtech$appendComponents(CircuitComponent[] original) {
        return MTTranscendentComponent.appendTo(original);
    }
}
