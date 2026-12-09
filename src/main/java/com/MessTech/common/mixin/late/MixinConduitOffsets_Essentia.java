package com.MessTech.common.mixin.late;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.MessTech.common.conduit.MTEnderEssentiaConduit;

import crazypants.enderio.conduit.IConduit;
import crazypants.enderio.conduit.geom.Offset;
import crazypants.enderio.conduit.geom.Offsets;

/** The eighth position reserved by Ender IO, alongside its seven built-in conduit types. */
@Mixin(value = Offsets.class, remap = false)
public abstract class MixinConduitOffsets_Essentia {

    @Inject(method = "get", at = @At("HEAD"), cancellable = true, remap = false)
    private static void messtech$essentiaOffset(Class<? extends IConduit> type, ForgeDirection dir,
        CallbackInfoReturnable<Offset> callback) {
        if (type != MTEnderEssentiaConduit.class) return;
        switch (Offsets.getAxisForDir(dir)) {
            case Y:
                callback.setReturnValue(Offset.SOUTH_EAST);
                break;
            case Z:
                callback.setReturnValue(Offset.EAST_DOWN);
                break;
            default:
                callback.setReturnValue(Offset.SOUTH_DOWN);
                break;
        }
    }
}
