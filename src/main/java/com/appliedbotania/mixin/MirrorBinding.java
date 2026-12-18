package com.appliedbotania.mixin;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.pool.InterfacePools;

import vazkii.botania.api.mana.IManaPool;
import vazkii.botania.common.item.ItemManaMirror;

@Mixin(value = ItemManaMirror.class, remap = false)
abstract class MirrorBinding {

    @Inject(method = "getManaPool", at = @At("RETURN"), cancellable = true, require = 1)
    private void appliedbotania$filter(ItemStack stack, CallbackInfoReturnable<IManaPool> cir) {
        if (InterfacePools.rejected(cir.getReturnValue())) cir.setReturnValue(null);
    }
}
