package com.appliedbotania;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;

@LateMixin
public final class AppliedBotaniaMixins implements ILateMixinLoader {

    public String getMixinConfig() {
        return "mixins.appliedbotania.late.json";
    }

    public List<String> getMixins(Set<String> loadedMods) {
        return Arrays.asList(
            "ManaRequests",
            "UpgradeSlots",
            "InterfaceUpgrades",
            "InterfaceReceiver",
            "InterfaceChanges",
            "GeneratingBinding",
            "FunctionalBinding",
            "PoolItemBinding",
            "MirrorBinding",
            "SparkBinding",
            "SparkPathing",
            "SparkCapacity");
    }
}
