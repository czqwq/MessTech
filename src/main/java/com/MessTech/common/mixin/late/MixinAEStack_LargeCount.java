package com.MessTech.common.mixin.late;

import java.io.IOException;
import java.math.BigInteger;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.ae.AELargeCount;
import com.MessTech.common.ae.IAELargeCount;

import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEStack;
import io.netty.buffer.ByteBuf;

/** Retains overflowing positive totals; ordinary signed change events retain their original semantics. */
@Mixin(value = AEStack.class, remap = false)
public abstract class MixinAEStack_LargeCount implements IAELargeCount {

    @Shadow
    private long stackSize;

    @Unique
    private BigInteger messtech$largeCount;

    @Override
    public BigInteger messtech$getLargeCount() {
        return messtech$largeCount;
    }

    @Override
    public void messtech$setExactCount(BigInteger amount) {
        stackSize = AELargeCount.project(amount);
        messtech$largeCount = amount.compareTo(AELargeCount.LONG_MAX) > 0 ? amount : null;
    }

    @Inject(method = "setStackSize", at = @At("HEAD"))
    private void messtech$replaceCount(long amount, CallbackInfoReturnable<?> cir) {
        messtech$largeCount = null;
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void messtech$resetCount(CallbackInfoReturnable<?> cir) {
        messtech$largeCount = null;
    }

    @Inject(method = "incStackSize", at = @At("HEAD"), cancellable = true)
    private void messtech$addCount(long amount, CallbackInfo ci) {
        if (!((Object) this instanceof IAEItemStack || (Object) this instanceof IAEFluidStack)) return;
        BigInteger exact = AELargeCount.increment(stackSize, messtech$largeCount, amount);
        if (exact != null) {
            messtech$setExactCount(exact);
            ci.cancel();
        }
    }

    @Inject(method = "decStackSize", at = @At("HEAD"), cancellable = true)
    private void messtech$subtractCount(long amount, CallbackInfo ci) {
        if (!((Object) this instanceof IAEItemStack || (Object) this instanceof IAEFluidStack)) return;
        BigInteger exact = AELargeCount.decrement(stackSize, messtech$largeCount, amount);
        if (exact != null) {
            messtech$setExactCount(exact);
            ci.cancel();
        }
    }

    @ModifyArg(
        method = "writeToPacket",
        at = @At(
            value = "INVOKE",
            target = "Lio/netty/buffer/ByteBuf;writeByte(I)Lio/netty/buffer/ByteBuf;",
            ordinal = 0),
        index = 0)
    private int messtech$markLargeCount(int mask) {
        return messtech$largeCount == null ? mask : mask | AELargeCount.PACKET_FLAG;
    }

    @Inject(method = "writeToPacket", at = @At("TAIL"))
    private void messtech$writeLargeCount(ByteBuf buffer, CallbackInfo ci) throws IOException {
        if (messtech$largeCount != null) AELargeCount.write(buffer, messtech$largeCount);
    }
}
