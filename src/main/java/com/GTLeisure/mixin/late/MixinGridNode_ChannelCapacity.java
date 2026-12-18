package com.GTLeisure.mixin.late;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.GTLeisure.common.ae2.IChannelCapacity;

import appeng.api.networking.IGridBlock;
import appeng.api.networking.IGridHost;
import appeng.me.GridNode;

/**
 * Lets GTLeisure's wireless core report the dense capacity of its AE2 uplink node. The MessTech mixin for that mod's
 * own cables is independent: both RETURN injections only change the result for nodes implementing their respective
 * interface.
 */
@Mixin(value = GridNode.class, remap = false)
public abstract class MixinGridNode_ChannelCapacity {

    @Shadow(remap = false)
    @Final
    private IGridBlock gridProxy;

    @Inject(method = "getMaxChannels", at = @At("RETURN"), cancellable = true, remap = false)
    private void gtleisure$overrideChannelCapacity(CallbackInfoReturnable<Integer> cir) {
        final IGridHost machine = this.gridProxy.getMachine();
        if (machine instanceof IChannelCapacity capacity) {
            cir.setReturnValue(capacity.channelCapacity());
        }
    }
}
