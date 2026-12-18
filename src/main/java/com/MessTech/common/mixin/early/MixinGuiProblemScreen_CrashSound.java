package com.MessTech.common.mixin.early;

import net.minecraft.crash.CrashReport;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.client.MTCrashSound;

/**
 * BetterCrashes bypasses displayCrashReport on recovery. Both its crash and initialization error screens call this
 * constructor once, even when the log limit has been reached or the screen is resized later.
 */
@Pseudo
@Mixin(targets = "vfyjxf.bettercrashes.utils.GuiProblemScreen", remap = false)
public abstract class MixinGuiProblemScreen_CrashSound {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void messtech$playCrashSound(CrashReport report, CallbackInfo ci) {
        MTCrashSound.play(report, false);
    }
}
