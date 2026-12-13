package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.pattern.MachinePatternMetadata;
import com.github.vfyjxf.nee.network.packet.PacketNEIPatternRecipe;

import appeng.container.implementations.ContainerPatternTerm;

@Mixin(value = PacketNEIPatternRecipe.Handler.class, remap = false)
public abstract class MixinNEEPatternHandler_RecipeMap {

    @Inject(method = { "processRecipe", "craftingRecipe" }, at = @At("RETURN"))
    private void messtech$capture(ContainerPatternTerm container, PacketNEIPatternRecipe message, CallbackInfo ci) {
        MachinePatternMetadata
            .capture(container.getPatternTerminal(), ((MixinNEEPatternPacket_RecipeMap) message).messtech$getInput());
    }
}
