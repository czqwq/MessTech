package com.appliedbotania.mixin;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.pool.InterfacePools;

import vazkii.botania.api.subtile.SubTileEntity;
import vazkii.botania.api.subtile.SubTileGenerating;

@Mixin(value = SubTileGenerating.class, remap = false)
abstract class GeneratingBinding extends SubTileEntity {

    @Shadow
    private TileEntity linkedCollector;

    @Inject(method = "bindTo", at = @At("HEAD"), cancellable = true, require = 1)
    private void appliedbotania$bind(EntityPlayer player, ItemStack wand, int x, int y, int z, int side,
        CallbackInfoReturnable<Boolean> cir) {
        if (InterfacePools.rejected(
            supertile.getWorldObj()
                .getTileEntity(x, y, z)))
            cir.setReturnValue(false);
    }

    @Inject(method = "linkToForcefully", at = @At("HEAD"), cancellable = true, require = 1)
    private void appliedbotania$force(TileEntity tile, CallbackInfo ci) {
        if (InterfacePools.rejected(tile)) ci.cancel();
    }

    @Inject(method = "linkCollector", at = @At("RETURN"), require = 1)
    private void appliedbotania$refresh(CallbackInfo ci) {
        linkedCollector = InterfacePools.replacement(supertile, linkedCollector, true);
    }

    @Inject(method = "isValidBinding", at = @At("HEAD"), cancellable = true, require = 1)
    private void appliedbotania$valid(CallbackInfoReturnable<Boolean> cir) {
        if (InterfacePools.rejected(linkedCollector)) cir.setReturnValue(false);
    }
}
