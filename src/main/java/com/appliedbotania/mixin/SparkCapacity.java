package com.appliedbotania.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.channel.SparkBridge;

import appeng.me.GridNode;

@Mixin(value = GridNode.class, remap = false)
abstract class SparkCapacity {

    @Inject(method = "getMaxChannels", at = @At("RETURN"), cancellable = true, require = 1)
    private void appliedbotania$capacity(CallbackInfoReturnable<Integer> cir) {
        if (((GridNode) (Object) this).getMachine() instanceof SparkBridge.Port port)
            cir.setReturnValue(port.capacity(cir.getReturnValue()));
    }
}
