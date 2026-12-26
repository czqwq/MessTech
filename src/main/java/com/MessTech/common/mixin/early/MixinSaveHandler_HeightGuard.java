package com.MessTech.common.mixin.early;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.storage.SaveHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.MessTech.init.MessTech;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.StartupQuery;

/** Never feed extended sections to the vanilla reader, including when Forge falls back to level.dat_old. */
@Mixin(SaveHandler.class)
public abstract class MixinSaveHandler_HeightGuard {

    @ModifyArg(
        method = "loadWorldInfo",
        at = @At(
            value = "INVOKE",
            target = "Lcpw/mods/fml/common/FMLCommonHandler;handleWorldDataLoad(Lnet/minecraft/world/storage/SaveHandler;Lnet/minecraft/world/storage/WorldInfo;Lnet/minecraft/nbt/NBTTagCompound;)V",
            remap = false),
        index = 2,
        require = 2)
    private NBTTagCompound messtech$protectTallSave(NBTTagCompound tag) {
        NBTTagCompound data = tag.getCompoundTag("Data");
        if (!Loader.isModLoaded("extendedheight")
            && (data.hasKey("ExtendedHeight") || data.hasKey("ExtendedHeightCubic"))) {
            MessTech.LOG.error("Refusing to open an extended save with ENABLE_EXTENDED_HEIGHT=false");
            StartupQuery.abort();
        }
        return tag;
    }
}
