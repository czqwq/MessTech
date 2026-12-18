package com.MessTech.common.mixin.late;

import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.pattern.MachinePatternMetadata;

import appeng.container.implementations.ContainerPatternTerm;

@Mixin(value = ContainerPatternTerm.class, remap = false)
public abstract class MixinPatternContainer_RecipeMap {

    @Inject(method = "clear", at = @At("TAIL"))
    private void messtech$clearBinding(CallbackInfo ci) {
        MachinePatternMetadata
            .capture(((ContainerPatternTerm) (Object) this).getPatternTerminal(), new NBTTagCompound());
    }
}
