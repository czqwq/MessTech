package com.appliedbotania.mixin;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.pool.InterfacePools;

import vazkii.botania.common.item.ItemManaMirror;
import vazkii.botania.common.item.ItemObedienceStick;

@Mixin(value = { ItemManaMirror.class, ItemObedienceStick.class }, remap = false)
abstract class PoolItemBinding {

    @Inject(method = "onItemUse", at = @At("HEAD"), cancellable = true, remap = true, require = 1)
    private void appliedbotania$bind(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ, CallbackInfoReturnable<Boolean> cir) {
        if (InterfacePools.rejected(world.getTileEntity(x, y, z))) cir.setReturnValue(false);
    }
}
