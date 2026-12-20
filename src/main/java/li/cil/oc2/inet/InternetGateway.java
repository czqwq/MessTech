/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import li.cil.oc2.Config;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.ethernet.NetworkDevices;
import li.cil.oc2.inet.l3.AddressFilter;

/** Server-thread bridge between loaded OC2 Ethernet segments and the optional outbound NAT. */
public final class InternetGateway {

    public static final int GUI_ID = 48;
    private static final String ADDRESS_KEY = "gateway_address";
    private static final int DEFAULT_ADDRESS = 0xC0A800FE;
    private static final Map<DeviceTile, InternetConnection> GATEWAYS = new IdentityHashMap<>();
    private static final Map<DeviceTile, Long> EDITED = new WeakHashMap<>();
    private static InternetManager manager;

    private InternetGateway() {}

    public static void initialize() {
        InternetGateway listener = new InternetGateway();
        FMLCommonHandler.instance()
            .bus()
            .register(listener);
        MinecraftForge.EVENT_BUS.register(listener);
    }

    public static void tick(DeviceTile tile) {
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote || tile.isInvalid()) return;
        if (!configured() || !pay(tile, true)) {
            disconnect(tile);
            setActive(tile, false);
            return;
        }
        if (manager == null) manager = new InternetManager();
        InternetConnection connection = GATEWAYS.get(tile);
        if (connection != null && connection.isStopped()) {
            disconnect(tile);
            connection = null;
        }
        if (connection == null) {
            String origin = tile.getWorldObj().provider.dimensionId + " "
                + tile.xCoord
                + ","
                + tile.yCoord
                + ","
                + tile.zCoord;
            connection = manager.connect(origin, address(tile));
            if (connection != null) {
                GATEWAYS.put(tile, connection);
                NetworkDevices.bind(tile, side -> true, frame -> receive(tile, frame));
            }
        }
        boolean ready = connection != null && manager.available();
        setActive(tile, ready);
        if (!ready) return;
        byte[] frame;
        while ((frame = connection.poll()) != null) {
            if (!pay(tile, false) || !NetworkDevices.transmit(tile, frame)) break;
        }
    }

    private static void setActive(DeviceTile tile, boolean active) {
        if (tile.active() != active) tile.setActive(active);
    }

    private static void receive(DeviceTile tile, byte[] frame) {
        InternetConnection connection = GATEWAYS.get(tile);
        if (manager != null && manager.available()
            && connection != null
            && connection.canAccept(frame)
            && !tile.isInvalid()
            && configured()
            && pay(tile, false)) {
            connection.offer(frame);
        }
    }

    static boolean configured() {
        return Config.internetEnabled && Config.internetAllowedHosts != null
            && !Config.internetAllowedHosts.isEmpty()
            && Config.internetSessionsTotal > 0
            && Config.internetBytesPerSecond > 0
            && Config.internetBytesPerSecondTotal > 0;
    }

    static boolean pay(DeviceTile tile, boolean simulate) {
        if (!Config.internetGatewaysUseEnergy()) return true;
        return tile.consumeEnergy(Config.internetGatewayEnergyPerPacket, simulate);
    }

    public static boolean activate(DeviceTile tile, EntityPlayer player) {
        if (!"internet_gateway".equals(tile.kind())) return false;
        World world = tile.getWorldObj();
        if (world != null && !world.isRemote && tile.canUse(player)) {
            player.openGui(OC2.INSTANCE, GUI_ID, world, tile.xCoord, tile.yCoord, tile.zCoord);
        }
        return true;
    }

    static int address(DeviceTile tile) {
        int address = tile.data()
            .getInteger(ADDRESS_KEY);
        return validAddress(address) ? address : DEFAULT_ADDRESS;
    }

    public static boolean validAddress(int address) {
        return AddressFilter.isGuestAddress(address) && (address & 255) != 0 && (address & 255) != 255;
    }

    static boolean setAddress(DeviceTile tile, int address) {
        if (!validAddress(address) || address == address(tile)) return false;
        // Bound restarts even if a player keeps closing and reopening the container.
        long now = tile.getWorldObj()
            .getTotalWorldTime();
        Long last = EDITED.get(tile);
        if (last != null && now - last < 20) return false;
        EDITED.put(tile, now);
        disconnect(tile);
        tile.data()
            .setInteger(ADDRESS_KEY, address);
        tile.sync();
        return true;
    }

    private static void disconnect(DeviceTile tile) {
        InternetConnection connection = GATEWAYS.remove(tile);
        if (connection != null) {
            connection.stop();
            NetworkDevices.unbind(tile);
        }
    }

    public static void unload(DeviceTile tile) {
        World world = tile.getWorldObj();
        if (world != null && world.isRemote) return;
        disconnect(tile);
        EDITED.remove(tile);
    }

    @SubscribeEvent
    public void onWorldUnload(WorldEvent.Unload event) {
        if (event.world.isRemote) return;
        for (DeviceTile tile : new ArrayList<>(GATEWAYS.keySet())) {
            if (tile.getWorldObj() == event.world) unload(tile);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || manager == null) return;
        if (!manager.matchesConfiguration()) {
            shutdown();
        } else {
            manager.tick();
        }
    }

    public static void shutdown() {
        for (DeviceTile tile : new ArrayList<>(GATEWAYS.keySet())) disconnect(tile);
        EDITED.clear();
        if (manager != null) {
            manager.close();
            manager = null;
        }
    }
}
