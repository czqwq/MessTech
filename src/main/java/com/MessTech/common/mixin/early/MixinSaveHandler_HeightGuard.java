package com.MessTech.common.mixin.early;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.storage.SaveHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.MessTech.init.MTHeightCompatibility;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;

/** All dimensions of one server share a handler. Client previews must never trigger a startup query. */
@Mixin(SaveHandler.class)
public abstract class MixinSaveHandler_HeightGuard implements MTHeightCompatibility.Save {

    @Unique
    private MTHeightCompatibility messtech$heightSession;

    @Override
    public MTHeightCompatibility messtech$heightSession() {
        return messtech$heightSession;
    }

    @ModifyArg(
        method = "loadWorldInfo",
        at = @At(
            value = "INVOKE",
            target = "Lcpw/mods/fml/common/FMLCommonHandler;handleWorldDataLoad(Lnet/minecraft/world/storage/SaveHandler;Lnet/minecraft/world/storage/WorldInfo;Lnet/minecraft/nbt/NBTTagCompound;)V",
            remap = false),
        index = 2,
        require = 2)
    private NBTTagCompound messtech$protectTallSave(NBTTagCompound tag) {
        if (messtech$heightSession == null && !Loader.isModLoaded("extendedheight")
            && FMLCommonHandler.instance()
                .getEffectiveSide()
                .isServer()) {
            messtech$heightSession = MTHeightCompatibility
                .open((SaveHandler) (Object) this, tag.getCompoundTag("Data"));
        }
        return tag;
    }

    @ModifyArg(
        method = { "saveWorldInfo", "saveWorldInfoWithPlayer" },
        at = @At(
            value = "INVOKE",
            target = "Lcpw/mods/fml/common/FMLCommonHandler;handleWorldDataSave(Lnet/minecraft/world/storage/SaveHandler;Lnet/minecraft/world/storage/WorldInfo;Lnet/minecraft/nbt/NBTTagCompound;)V",
            remap = false),
        index = 2,
        require = 2)
    private NBTTagCompound messtech$keepHeightTable(NBTTagCompound tag) {
        if (messtech$heightSession != null) messtech$heightSession.writeTable(tag.getCompoundTag("Data"));
        return tag;
    }
}
