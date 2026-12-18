package com.MessTech.common.mixin.late;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.MessTech.client.render.MTYsmAngelWings;

@Pseudo
@Mixin(targets = "software.bernie.geckolib3.geo.GeoReplacedEntityRenderer", remap = false)
public abstract class MixinGeoReplacedEntityRenderer_AngelWings {

    @Shadow
    public abstract float getWidthScale(Object entity);

    @Shadow
    public abstract float getHeightScale(Object entity);

    @Inject(method = "renderLayers", at = @At("TAIL"), require = 0)
    private void messtech$renderAngelWings(@Coerce Object model, EntityLivingBase entity, float limbSwing,
        float limbSwingAmount, float partialTick, float age, float headYaw, float headPitch, @Coerce Object color,
        CallbackInfo ci) {
        if (entity instanceof EntityPlayer player) {
            MTYsmAngelWings.render(player, model, getWidthScale(player), getHeightScale(player), partialTick);
        }
    }
}
