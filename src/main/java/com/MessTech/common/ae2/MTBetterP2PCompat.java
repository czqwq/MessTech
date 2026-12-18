package com.MessTech.common.ae2;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import net.minecraft.init.Blocks;

import com.MessTech.common.items.MTItems;
import com.MessTech.init.MessTech;

import appeng.api.definitions.IItemDefinition;
import appeng.core.features.ActivityState;
import appeng.core.features.ItemDefinition;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Optional Advanced Memory Card integration. BetterP2P 1.4.8 has no public registration API. */
public final class MTBetterP2PCompat {

    // Both sides must agree on this ID. Programmable Hatches uses 101 and 102.
    private static final int TYPE_ID = 103;

    private MTBetterP2PCompat() {}

    public static void register() {
        if (!Loader.isModLoaded("betterp2p")) return;
        try {
            Object proxy = Class.forName("com.projecturanus.betterp2p.BetterP2P")
                .getField("proxy")
                .get(null);
            Class<?> type = proxy.getClass();
            Class<?> part = MTPartSuperconductorP2P.class;
            if (type.getMethod("getP2PFromClass", Class.class)
                .invoke(proxy, part) != null) return;
            if (type.getMethod("getP2PFromIndex", int.class)
                .invoke(proxy, TYPE_ID) != null) {
                MessTech.LOG.warn("BetterP2P ID {} is occupied, skipping superconducting GT EU registration", TYPE_ID);
                return;
            }
            IItemDefinition item = new ItemDefinition(MTItems.superconductorP2P, ActivityState.Enabled);
            if (FMLCommonHandler.instance()
                .getSide()
                .isClient()) {
                registerClient(proxy, item);
            } else {
                Method register = type
                    .getDeclaredMethod("registerTunnel", IItemDefinition.class, int.class, Class.class);
                register.setAccessible(true);
                register.invoke(proxy, item, TYPE_ID, part);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            MessTech.LOG.warn("Failed to register the superconducting GT EU tunnel with BetterP2P", e);
        }
    }

    @SideOnly(Side.CLIENT)
    private static void registerClient(Object proxy, IItemDefinition item) throws ReflectiveOperationException {
        // Resolve Kotlin only on clients with BetterP2P. Fetch the icon lazily across texture reloads.
        Class<?> function = Class.forName("kotlin.jvm.functions.Function1");
        Object icon = Proxy
            .newProxyInstance(function.getClassLoader(), new Class<?>[] { function }, (self, method, args) -> {
                switch (method.getName()) {
                    case "invoke":
                        return Blocks.obsidian.getIcon(0, 0);
                    case "equals":
                        return self == args[0];
                    case "hashCode":
                        return System.identityHashCode(self);
                    case "toString":
                        return "Superconducting GT EU icon";
                    default:
                        throw new UnsupportedOperationException(method.getName());
                }
            });
        Method register = proxy.getClass()
            .getDeclaredMethod("registerTunnel", IItemDefinition.class, int.class, Class.class, function);
        register.setAccessible(true);
        register.invoke(proxy, item, TYPE_ID, MTPartSuperconductorP2P.class, icon);
    }
}
