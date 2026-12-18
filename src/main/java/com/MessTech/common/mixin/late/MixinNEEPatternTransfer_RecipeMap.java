package com.MessTech.common.mixin.late;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.nei.MachinePatternRecipeSource;
import com.github.vfyjxf.nee.nei.NEEPatternTerminalHandler;
import com.github.vfyjxf.nee.network.packet.PacketNEIPatternRecipe;

import codechicken.nei.recipe.IRecipeHandler;

@Mixin(value = NEEPatternTerminalHandler.class, remap = false)
public abstract class MixinNEEPatternTransfer_RecipeMap {

    @Inject(method = "packRecipe", at = @At("RETURN"))
    private void messtech$capture(IRecipeHandler recipe, int index, int multiplier,
        CallbackInfoReturnable<PacketNEIPatternRecipe> ci) {
        var input = ((MixinNEEPatternPacket_RecipeMap) ci.getReturnValue()).messtech$getInput();
        MachinePatternRecipeSource.write(input, recipe, index);
    }
}
