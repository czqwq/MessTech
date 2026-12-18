package com.colossalchest2;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.Side;

@LateMixin
public final class StationMixins implements ILateMixinLoader {

    @Override
    public String getMixinConfig() {
        return "mixins.colossalchests2.late.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        if (!loadedMods.contains("TConstruct")
            || getClass().getResource("/tconstruct/api/IExtendedStackLimitProvider.class") == null)
            return Collections.emptyList();
        if (FMLLaunchHandler.side() == Side.CLIENT && loadedMods.contains("NotEnoughItems")
            && getClass().getResource("/tconstruct/plugins/nei/CraftingStationOverlayHandler.class") != null)
            return Arrays.asList("CraftingStationLogicMixin", "CraftingStationContainerMixin", "StationOverlayMixin");
        return Arrays.asList("CraftingStationLogicMixin", "CraftingStationContainerMixin");
    }
}
