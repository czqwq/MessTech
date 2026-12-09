package com.MessTech.common.machine.AIC.assembly;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import net.minecraft.inventory.InventoryCrafting;

import com.MessTech.common.machine.hatch.MTAssemblyUplinkHatch;
import com.MessTech.init.MessTech;

import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import cpw.mods.fml.common.Loader;

/** Optional ProgHatches bulk dispatch, without making its API a required class-loading dependency. */
public final class AssemblyCraftingMedium {

    private static final String BULK_INTERFACE = "reobf.proghatches.gt.metatileentity.util.IMultiplePatternPushable";

    private AssemblyCraftingMedium() {}

    public static ICraftingMedium create(MTAssemblyUplinkHatch hatch) {
        if (!Loader.isModLoaded("programmablehatches")) return hatch;
        try {
            Class<?> bulk = Class.forName(
                BULK_INTERFACE,
                false,
                hatch.getClass()
                    .getClassLoader());
            Method push = bulk
                .getMethod("pushPatternMulti", ICraftingPatternDetails.class, InventoryCrafting.class, int.class);
            if (!bulk.isInterface() || push.getReturnType() != int[].class)
                throw new IllegalArgumentException("Unsupported bulk crafting API");
            // The CPU mixin tests the medium supplied to addCraftingOption, not the hatch inventory or node.
            return (ICraftingMedium) Proxy.newProxyInstance(
                bulk.getClassLoader(),
                new Class<?>[] { ICraftingMedium.class, bulk },
                (self, method, arguments) -> switch (method.getName()) {
                case "pushPatternMulti" -> hatch.pushPatternMulti(
                    (ICraftingPatternDetails) arguments[0],
                    (InventoryCrafting) arguments[1],
                    (Integer) arguments[2]);
                case "pushPattern" -> hatch
                    .pushPattern((ICraftingPatternDetails) arguments[0], (InventoryCrafting) arguments[1]);
                case "isBusy" -> hatch.isBusy();
                case "getCrafterIcon" -> hatch.getCrafterIcon();
                case "getBlockingMode" -> hatch.getBlockingMode();
                case "getScheduledReason" -> hatch.getScheduledReason();
                case "hashCode" -> System.identityHashCode(self);
                case "equals" -> self == arguments[0];
                case "toString" -> "MessTechAssemblyBulkMedium";
                default -> throw new UnsupportedOperationException(method.toString());
                });
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            MessTech.LOG.warn("Cannot enable optional assembly bulk dispatch; using ordinary AE dispatch", unavailable);
            return hatch;
        }
    }
}
