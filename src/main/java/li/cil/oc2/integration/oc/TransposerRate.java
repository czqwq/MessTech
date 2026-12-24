/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import net.minecraft.nbt.NBTTagCompound;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;
import li.cil.oc.Settings;

/** Rate used by OC1's transposer.transferFluid. Native OC2 moveFluid is independent of it. */
public final class TransposerRate {

    // OC 1.12.68-GTNH, application.conf / misc.transposerFluidTransferRate and TransposerData.
    static final int DEFAULT = 16_000;
    static final String KEY = "oc:fluidTransferRate";

    private TransposerRate() {}

    public static void copy(NBTTagCompound from, NBTTagCompound to) {
        if (from.hasKey(KEY, 3) && from.getInteger(KEY) >= 0) to.setInteger(KEY, from.getInteger(KEY));
    }

    public static int get(NBTTagCompound data) {
        if (data.hasKey(KEY, 3) && data.getInteger(KEY) >= 0) return data.getInteger(KEY);
        if (Loader.isModLoaded(OCEnvironment.MOD_ID)) {
            try {
                return configured();
            } catch (LinkageError ignored) {
                // Older OC builds predate this GTNH setting.
            }
        }
        return DEFAULT;
    }

    @Optional.Method(modid = OCEnvironment.MOD_ID)
    private static int configured() {
        Settings settings = Settings.get();
        return settings == null ? DEFAULT : Math.max(0, settings.transposerFluidTransferRate());
    }
}
