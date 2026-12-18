package com.MessTech.common.mixin.early;

import net.minecraft.client.Minecraft;
import net.minecraft.crash.CrashReport;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.client.MTCrashSound;

@Mixin(Minecraft.class)
public abstract class MixinMinecraft_CrashSound {

    @Inject(method = "displayCrashReport", at = @At("HEAD"))
    private void messtech$playCrashSound(CrashReport report, CallbackInfo ci) {
        MTCrashSound.play(report, true);
    }
}
