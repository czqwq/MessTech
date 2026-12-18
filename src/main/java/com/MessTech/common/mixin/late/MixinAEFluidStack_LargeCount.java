package com.MessTech.common.mixin.late;

import java.io.IOException;
import java.math.BigInteger;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.ae.AELargeCount;
import com.MessTech.common.ae.IAELargeCount;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.AEFluidStack;
import io.netty.buffer.ByteBuf;

@Mixin(value = AEFluidStack.class, remap = false)
public abstract class MixinAEFluidStack_LargeCount {

    @WrapOperation(
        method = "add(Lappeng/api/storage/data/IAEFluidStack;)V",
        at = @At(value = "INVOKE", target = "Lappeng/util/item/AEFluidStack;incStackSize(J)V"))
    private void messtech$mergeCount(AEFluidStack target, long amount, Operation<Void> original, IAEFluidStack source) {
        AELargeCount.add(target, source);
    }

    @Inject(method = "copy()Lappeng/api/storage/data/IAEFluidStack;", at = @At("RETURN"))
    private void messtech$copyCount(CallbackInfoReturnable<IAEFluidStack> cir) {
        AELargeCount.copy((IAEFluidStack) (Object) this, cir.getReturnValue());
    }

    @WrapMethod(method = "loadFluidStackFromPacket")
    private static IAEFluidStack messtech$readCount(ByteBuf buffer, Operation<IAEFluidStack> original)
        throws IOException {
        boolean extended = (buffer.getByte(buffer.readerIndex()) & AELargeCount.PACKET_FLAG) != 0;
        IAEFluidStack result = original.call(buffer);
        if (extended) {
            BigInteger exact = AELargeCount.read(buffer);
            if (result instanceof IAELargeCount count) count.messtech$setExactCount(exact);
        }
        return result;
    }
}
