package com.MessTech.common.mixin.early;

import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.init.MTWorldHeight;

import cpw.mods.fml.common.Loader;

@Mixin(WorldProvider.class)
public abstract class MixinWorldProvider_ExtendedHeight {

    // Extended Height resolves the range in World.<init> immediately after this final method returns.
    // WorldEvent.Load is too late. A startup-only ID list would miss newly opened personal dimensions.
    @Inject(method = "registerWorld", at = @At("RETURN"), require = 1)
    private void messtech$requestHeight(World world, CallbackInfo ci) {
        if (world instanceof WorldServer && Loader.isModLoaded("extendedheight")) {
            MTWorldHeight.request(world);
        }
    }
}
