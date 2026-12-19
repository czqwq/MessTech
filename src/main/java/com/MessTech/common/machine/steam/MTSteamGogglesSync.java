package com.MessTech.common.machine.steam;

import static gregtech.common.powergoggles.PowerGogglesConstants.TICKS_BETWEEN_MEASUREMENTS;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;

import com.MessTech.common.network.MTNetwork;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Send only the wearer's current network. All balances and sampling decisions stay on the server. */
public final class MTSteamGogglesSync {

    private static final MTSteamGogglesSync INSTANCE = new MTSteamGogglesSync();
    private final Map<UUID, LastSample> wearers = new HashMap<>();

    private MTSteamGogglesSync() {}

    public static void register() {
        FMLCommonHandler.instance()
            .bus()
            .register(INSTANCE);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side.isClient()
            || !(event.player instanceof EntityPlayerMP player)
            || player.playerNetServerHandler == null) return;

        UUID wearer = player.getUniqueID();
        LastSample last = wearers.get(wearer);
        boolean worn = player.isEntityAlive() && MTSteamGoggles.isWorn(player);
        if (!worn && last == null) return;
        // Use the same clock in every dimension, independent of daylight and the player's respawn timer.
        World world = DimensionManager.getWorld(0);
        if (world == null) return;
        long tick = world.getTotalWorldTime();
        if (!worn) {
            wearers.remove(wearer);
            MTNetwork.NETWORK.sendTo(new MTSteamGogglesPacket(null, BigInteger.ZERO, tick), player);
            return;
        }

        UUID network = MTSteamNetworkRuntime.getDefaultNetwork(wearer);
        if (last != null && last.network.equals(network)
            && tick >= last.tick
            && tick - last.tick < TICKS_BETWEEN_MEASUREMENTS) return;
        MTNetwork.NETWORK
            .sendTo(new MTSteamGogglesPacket(network, MTSteamNetworkRuntime.getSteam(wearer), tick), player);
        wearers.put(wearer, new LastSample(network, tick));
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        wearers.remove(event.player.getUniqueID());
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        wearers.remove(event.player.getUniqueID());
    }

    @SubscribeEvent
    public void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        wearers.remove(event.player.getUniqueID());
    }

    @SubscribeEvent
    public void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        wearers.remove(event.player.getUniqueID());
    }

    private static final class LastSample {

        private final UUID network;
        private final long tick;

        private LastSample(UUID network, long tick) {
            this.network = network;
            this.tick = tick;
        }
    }
}
