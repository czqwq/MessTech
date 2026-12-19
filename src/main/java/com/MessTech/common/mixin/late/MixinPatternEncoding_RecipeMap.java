package com.MessTech.common.mixin.late;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.MessTech.common.pattern.MachinePatternMetadata;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.parts.IPatternTerminal;
import appeng.helpers.PatternEncodingHelper;

@Mixin(value = PatternEncodingHelper.class, remap = false)
public abstract class MixinPatternEncoding_RecipeMap {

    // TenkeiTech redirects the slot write and can replace the output stack while retaining its encoded tag.
    @WrapOperation(
        method = "encode",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/item/ItemStack;setTagCompound(Lnet/minecraft/nbt/NBTTagCompound;)V",
            remap = true),
        require = 1)
    private static void messtech$stamp(ItemStack output, NBTTagCompound tag, Operation<Void> original,
        IPatternTerminal terminal) {
        original.call(output, tag);
        MachinePatternMetadata.stamp(terminal, output);
    }
}
