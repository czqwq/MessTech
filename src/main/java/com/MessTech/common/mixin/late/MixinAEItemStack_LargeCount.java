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

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import io.netty.buffer.ByteBuf;

@Mixin(value = AEItemStack.class, remap = false)
public abstract class MixinAEItemStack_LargeCount {

    @WrapOperation(
        method = "add(Lappeng/api/storage/data/IAEItemStack;)V",
        at = @At(value = "INVOKE", target = "Lappeng/util/item/AEItemStack;incStackSize(J)V"))
    private void messtech$mergeCount(AEItemStack target, long amount, Operation<Void> original, IAEItemStack source) {
        AELargeCount.add(target, source);
    }

    @Inject(method = "copy()Lappeng/api/storage/data/IAEItemStack;", at = @At("RETURN"))
    private void messtech$copyCount(CallbackInfoReturnable<IAEItemStack> cir) {
        AELargeCount.copy((IAEItemStack) (Object) this, cir.getReturnValue());
    }

    @WrapMethod(method = "loadItemStackFromPacket")
    private static IAEItemStack messtech$readCount(ByteBuf buffer, Operation<IAEItemStack> original)
        throws IOException {
        boolean extended = (buffer.getByte(buffer.readerIndex()) & AELargeCount.PACKET_FLAG) != 0;
        IAEItemStack result = original.call(buffer);
        if (extended) {
            // Consume even when an unknown item made AE2 return null, preserving the next entry's framing.
            BigInteger exact = AELargeCount.read(buffer);
            if (result instanceof IAELargeCount count) count.messtech$setExactCount(exact);
        }
        return result;
    }
}
