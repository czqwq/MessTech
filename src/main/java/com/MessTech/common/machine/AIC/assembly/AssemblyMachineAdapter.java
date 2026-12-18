package com.MessTech.common.machine.AIC.assembly;

import com.MessTech.common.machine.AIC.assembly.AssemblyMachineCatalog.Configuration;
import com.MessTech.init.MessTech;

import cpw.mods.fml.common.Loader;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;

/** Only this service boundary is visible to the core. Its signatures must stay free of optional mod types. */
interface AssemblyMachineAdapter {

    boolean supports(IMetaTileEntity machine);

    void charge(IMetaTileEntity machine, int profile, AssemblyResources bill);

    AssemblyProfile evaluate(Configuration source, RecipeMap<?> pool, GTRecipe recipe, long voltage,
        AssemblyResources inputs, int heat);

    static boolean dynamic(Configuration source) {
        return find(source.machine()) != null;
    }

    static AssemblyMachineAdapter find(IMetaTileEntity machine) {
        if (machine == null || !machine.getClass()
            .getName()
            .startsWith("com.Nxer.TwistSpaceTechnology.")) return null;
        var adapter = OptionalTST.INSTANCE;
        return adapter != null && adapter.supports(machine) ? adapter : null;
    }

    final class OptionalTST {

        private static final AssemblyMachineAdapter INSTANCE = load();

        private static AssemblyMachineAdapter load() {
            if (!Loader.isModLoaded("TwistSpaceTechnology")) return null;
            try {
                return new TSTAssemblyAdapter();
            } catch (LinkageError | RuntimeException incompatible) {
                MessTech.LOG.warn("Could not load optional TST assembly integration", incompatible);
                return null;
            }
        }
    }
}
