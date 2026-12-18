package com.GTLeisure.common.network;

import com.GTLeisure.GTLeisure;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

/** The independent SimpleNetworkWrapper channel owned by GTLeisure. */
public final class GTLeisureNetwork {

    public static final SimpleNetworkWrapper NETWORK = NetworkRegistry.INSTANCE.newSimpleChannel(GTLeisure.MODID);

    private static boolean initialized;

    private GTLeisureNetwork() {}

    public static synchronized void register() {
        if (initialized) return;
        initialized = true;
        NETWORK.registerMessage(OpenWirelessPickerPacket.Handler.class, OpenWirelessPickerPacket.class, 0, Side.SERVER);
    }
}
