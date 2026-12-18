package com.MessTech.common.mixin.early;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.FoodStats;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.common.potion.MTFoodStatsOwner;
import com.MessTech.common.potion.MTSustenanceEffects;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

/**
 * Protects food-stat decreases. The higher priority allows FIELD injections into AppleCore's priority-1000
 * overwritten onUpdate method after the mixin applicator has merged it.
 */
@Mixin(value = FoodStats.class, priority = 1100)
public abstract class MixinFoodStats_Nourishment implements MTFoodStatsOwner {

    @Unique
    private EntityPlayer messTech$owner;

    @Override
    public void messTech$setOwner(EntityPlayer player) {
        messTech$owner = player;
    }

    @Inject(method = "onUpdate", at = @At("HEAD"), require = 1)
    private void messTech$updateOwner(EntityPlayer player, CallbackInfo ci) {
        // Also bind replacement FoodStats instances supplied by server implementations or other mods.
        messTech$owner = player;
    }

    @WrapOperation(
        method = { "addStats", "onUpdate" },
        at = @At(value = "FIELD", target = "Lnet/minecraft/util/FoodStats;foodLevel:I", opcode = Opcodes.PUTFIELD),
        require = 1)
    private void messTech$preserveHunger(FoodStats food, int value, Operation<Void> original) {
        if (value < food.getFoodLevel() && messTech$owner != null && MTSustenanceEffects.preservesFood(messTech$owner))
            return;
        original.call(food, value);
    }

    @WrapOperation(
        method = { "addStats", "onUpdate" },
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/util/FoodStats;foodSaturationLevel:F",
            opcode = Opcodes.PUTFIELD),
        require = 1)
    private void messTech$preserveSaturation(FoodStats food, float value, Operation<Void> original) {
        if (value < food.getSaturationLevel() && messTech$owner != null
            && MTSustenanceEffects.preservesFood(messTech$owner)) return;
        original.call(food, value);
    }

    @Inject(method = "addExhaustion", at = @At("HEAD"), cancellable = true, require = 1)
    private void messTech$preventExhaustion(float exhaustion, CallbackInfo ci) {
        if (exhaustion > 0.0F && messTech$owner != null && MTSustenanceEffects.preservesFood(messTech$owner))
            ci.cancel();
    }
}
