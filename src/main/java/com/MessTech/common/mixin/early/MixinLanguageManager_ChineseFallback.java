package com.MessTech.common.mixin.early;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.resources.LanguageManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Load Simplified Chinese across all resource domains before applying either Chinese variant. */
@Mixin(LanguageManager.class)
public abstract class MixinLanguageManager_ChineseFallback {

    @ModifyArg(
        method = "onResourceManagerReload",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/resources/Locale;loadLocaleDataFiles(Lnet/minecraft/client/resources/IResourceManager;Ljava/util/List;)V"),
        index = 1)
    private List<String> messtech$chineseFallback(List<String> languages) {
        if (languages.contains("zh_CN")) {
            return languages;
        }
        for (int i = 0; i < languages.size(); i++) {
            String language = languages.get(i);
            if ("gpt_CN".equals(language) || "meme_CN".equals(language)) {
                List<String> withChinese = new ArrayList<>(languages);
                withChinese.add(i, "zh_CN");
                return withChinese;
            }
        }
        return languages;
    }
}
