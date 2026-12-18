package com.MessTech.common.mixin.early;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.potion.MTFoodStatsOwner;
import com.MessTech.common.potion.MTSustenanceEffects;
import com.mojang.authlib.GameProfile;

@Mixin(EntityPlayer.class)
public abstract class MixinEntityPlayer_Sustenance {

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void messTech$bindFoodStats(World world, GameProfile profile, CallbackInfo ci) {
        EntityPlayer player = (EntityPlayer) (Object) this;
        ((MTFoodStatsOwner) player.getFoodStats()).messTech$setOwner(player);
    }

    @ModifyVariable(
        method = "damageEntity",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/entity/player/EntityPlayer;setAbsorptionAmount(F)V",
            shift = At.Shift.AFTER),
        argsOnly = true,
        ordinal = 0,
        require = 1)
    private float messTech$compensateDamage(float damage) {
        return MTSustenanceEffects.compensateDamage((EntityPlayer) (Object) this, damage);
    }

}
