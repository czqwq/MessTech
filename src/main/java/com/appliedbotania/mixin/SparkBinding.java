package com.appliedbotania.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.pool.InterfacePools;

import vazkii.botania.api.mana.spark.ISparkAttachable;
import vazkii.botania.common.entity.EntitySpark;

@Mixin(value = EntitySpark.class, remap = false)
abstract class SparkBinding {

    @Inject(method = "getAttachedTile", at = @At("RETURN"), cancellable = true, require = 1)
    private void appliedbotania$filter(CallbackInfoReturnable<ISparkAttachable> cir) {
        if (InterfacePools.rejected(cir.getReturnValue())) cir.setReturnValue(null);
    }
}
