package com.MessTech.common.network;

import com.MessTech.common.machine.steam.MTSteamGogglesPacket;
import com.MessTech.common.network.base.PayloadHandler;
import com.MessTech.common.network.base.ServerboundPacket;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

/**
 * MessTech's one network channel, modelled on GT-Not-Leisure's {@code NetWorkHandler}. Packets are numbered in
 * registration order, so a new one must be appended (never inserted) once a world has been played with the old build.
 */
public final class MTNetwork {

    public static final SimpleNetworkWrapper NETWORK = NetworkRegistry.INSTANCE.newSimpleChannel("MessTech");

    private static int nextPacketId;
    private static boolean initialized;

    private MTNetwork() {}

    public static synchronized void register() {
        if (initialized) return;
        initialized = true;
        nextPacketId = 0;
        registerServerbound(PatternImportHandler.class);
        // ID 1 belonged to the wireless picker before it moved to GTLeisure's own channel. Keep the slot reserved so
        // existing MessTech packet ids (essentia connection, angel wings) do not shift.
        nextPacketId++;
        registerServerbound(com.MessTech.common.conduit.MTEssentiaConnectionPacket.class);
        NETWORK.registerMessage(
            AngelWingsFlightPacket.Handler.class,
            AngelWingsFlightPacket.class,
            nextPacketId++,
            Side.CLIENT);
        NETWORK.registerMessage(
            MTSteamGogglesPacket.Handler.class,
            MTSteamGogglesPacket.class,
            nextPacketId++,
            Side.CLIENT);
        NETWORK.registerMessage(OmegaFieldPacket.Handler.class, OmegaFieldPacket.class, nextPacketId++, Side.CLIENT);
    }

    public static <T extends ServerboundPacket> void registerServerbound(Class<T> packet) {
        registerServerbound(PayloadHandler.Server.class, packet);
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static <T extends ServerboundPacket> void registerServerbound(Class<? extends IMessageHandler> handler,
        Class<T> packet) {
        NETWORK.registerMessage((Class) handler, packet, nextPacketId++, Side.SERVER);
    }
}
