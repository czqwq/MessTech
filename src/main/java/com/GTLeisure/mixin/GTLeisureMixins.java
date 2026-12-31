package com.GTLeisure.mixin;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;

/** Late-mixin loader for the wireless hatch tab and the GTLeisure AE channel-capacity bridge. */
@LateMixin
@SuppressWarnings("unused")
public final class GTLeisureMixins implements ILateMixinLoader {

    @Override
    public String getMixinConfig() {
        return "mixins.gtleisure.late.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        List<String> mixins = new ArrayList<>();
        if (!loadedMods.contains("appliedenergistics2")) return mixins;

        mixins.add("MixinGridNode_ChannelCapacity");
        if (loadedMods.contains("gregtech")) {
            mixins.add("MixinMTETieredMachineBlockBaseGui_WirelessTab");
        }
        return mixins;
    }
}
