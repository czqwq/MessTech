package com.MessTech.common.items;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.PlayerCapabilities;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent.StartTracking;

import com.MessTech.common.network.AngelWingsFlightPacket;
import com.MessTech.common.network.MTNetwork;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.gameevent.TickEvent.Phase;
import cpw.mods.fml.common.gameevent.TickEvent.PlayerTickEvent;
import cpw.mods.fml.relauncher.Side;

public final class MTAngelWingsFlight {

    // PlayerCapabilities is saved too. Keep the grant marker with it so an interrupted server can reconcile it on
    // login.
    private static final String GRANTED_FLIGHT = "MessTechAngelWingsFlight";
    private final Set<EntityPlayerMP> flyingWithEma = Collections.newSetFromMap(new WeakHashMap<>());

    public static void init() {
        MTAngelWingsFlight flight = new MTAngelWingsFlight();
        FMLCommonHandler.instance()
            .bus()
            .register(flight);
        MinecraftForge.EVENT_BUS.register(flight);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTick(PlayerTickEvent event) {
        if (event.side != Side.SERVER || event.phase != Phase.END || !(event.player instanceof EntityPlayerMP player)) {
            return;
        }

        int style = player.isEntityAlive() ? MTItems.angelWings.getEquippedStyle(player) : MTItemAngelWings.UNEQUIPPED;
        if (updatePermission(player, style != MTItemAngelWings.UNEQUIPPED)) player.sendPlayerAbilities();

        boolean flying = style == MTItemAngelWings.EMA && player.capabilities.isFlying;
        boolean changed = flying ? flyingWithEma.add(player) : flyingWithEma.remove(player);
        if (changed) {
            // Vanilla sends ability packets only to the wearer. This bit drives the cosmetics for other clients.
            player.getServerForPlayer()
                .getEntityTracker()
                .func_151247_a(
                    player,
                    MTNetwork.NETWORK.getPacketFrom(new AngelWingsFlightPacket(player.getEntityId(), flying)));
        }
    }

    @SubscribeEvent
    public void onStartTracking(StartTracking event) {
        if (event.target instanceof EntityPlayerMP wearer && event.entityPlayer instanceof EntityPlayerMP viewer
            && wearer.capabilities.isFlying
            && MTItems.angelWings.hasEmaWings(wearer)) {
            MTNetwork.NETWORK.sendTo(new AngelWingsFlightPacket(wearer.getEntityId(), true), viewer);
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP player) {
            updatePermission(player, false);
            flyingWithEma.remove(player);
        }
    }

    private static boolean updatePermission(EntityPlayerMP player, boolean equipped) {
        PlayerCapabilities abilities = player.capabilities;
        NBTTagCompound data = player.getEntityData();
        if (abilities.isCreativeMode) {
            data.removeTag(GRANTED_FLIGHT);
            return false;
        }
        if (equipped) {
            if (abilities.allowFlying) return false;
            abilities.allowFlying = true;
            data.setBoolean(GRANTED_FLIGHT, true);
            return true;
        }
        if (!data.getBoolean(GRANTED_FLIGHT)) return false;

        data.removeTag(GRANTED_FLIGHT);
        boolean changed = abilities.allowFlying || abilities.isFlying;
        abilities.allowFlying = false;
        abilities.isFlying = false;
        return changed;
    }
}
