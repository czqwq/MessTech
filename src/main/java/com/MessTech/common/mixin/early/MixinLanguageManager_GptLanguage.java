package com.MessTech.common.mixin.early;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.resources.LanguageManager;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Loads Simplified Chinese for every resource domain before applying the independent GPT language. */
@Mixin(LanguageManager.class)
public abstract class MixinLanguageManager_GptLanguage {

    @ModifyArg(
        method = "onResourceManagerReload",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/resources/Locale;loadLocaleDataFiles(Lnet/minecraft/client/resources/IResourceManager;Ljava/util/List;)V"),
        index = 1)
    private List<String> messtech$gptChineseFallback(List<String> languages) {
        int gptIndex = languages.indexOf("gpt_CN");
        if (gptIndex < 0 || languages.contains("zh_CN")) {
            return languages;
        }
        List<String> withChinese = new ArrayList<>(languages);
        withChinese.add(gptIndex, "zh_CN");
        return withChinese;
    }
}
