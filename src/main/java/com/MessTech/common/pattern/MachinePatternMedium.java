package com.MessTech.common.pattern;

import java.lang.reflect.Proxy;

import net.minecraft.inventory.InventoryCrafting;

import com.MessTech.common.machine.hatch.MTMachinePatternInput;
import com.MessTech.init.MessTech;

import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import cpw.mods.fml.common.Loader;

/** CPU optimization reserves and debits exactly the batches accepted by the hatch. */
public final class MachinePatternMedium {

    public interface Bulk extends ICraftingMedium {

        /** Accept up to maximum batches using a single-batch prototype. Returns batches accepted by this call. */
        int[] pushPatternMulti(ICraftingPatternDetails details, InventoryCrafting table, int maximum);

        /** Maximum combined amount per input slot; native machine input buffers split int-sized stacks. */
        default long batchInputLimit() {
            return Integer.MAX_VALUE;
        }
    }

    private MachinePatternMedium() {}

    public static ICraftingMedium create(MTMachinePatternInput hatch) {
        if (!Loader.isModLoaded("programmablehatches")) return hatch;
        try {
            Class<?> bulk = Class.forName("reobf.proghatches.gt.metatileentity.util.IMultiplePatternPushable");
            return (ICraftingMedium) Proxy.newProxyInstance(
                bulk.getClassLoader(),
                new Class<?>[] { Bulk.class, bulk },
                (self, method, args) -> switch (method.getName()) {
                case "pushPatternMulti" -> hatch.pushPatternMulti(
                    (ICraftingPatternDetails) args[0],
                    (InventoryCrafting) args[1],
                    (Integer) args[2]);
                case "pushPattern" -> hatch.pushPattern((ICraftingPatternDetails) args[0], (InventoryCrafting) args[1]);
                case "batchInputLimit" -> hatch.batchInputLimit();
                case "isBusy" -> hatch.isBusy();
                case "getCrafterIcon" -> hatch.getCrafterIcon();
                case "getBlockingMode" -> hatch.getBlockingMode();
                case "getScheduledReason" -> hatch.getScheduledReason();
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == args[0];
                case "toString" -> "MessTechMachinePatternMedium";
                default -> throw new UnsupportedOperationException(method.toString());
                });
        } catch (ReflectiveOperationException | LinkageError invalid) {
            MessTech.LOG.warn("Cannot enable machine pattern bulk dispatch", invalid);
            return hatch;
        }
    }
}
