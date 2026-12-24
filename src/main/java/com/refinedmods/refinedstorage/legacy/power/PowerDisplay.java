package com.refinedmods.refinedstorage.legacy.power;

import net.minecraft.entity.player.EntityPlayerMP;

import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;

/** One server-to-client message per login. Inventory rendering never changes the integrated server's own settings. */
public final class PowerDisplay implements IMessage, IMessageHandler<PowerDisplay, IMessage> {

    private static final int CAPACITY_BYTES = 1 + 4 * Integer.BYTES;
    private static final int ACTION_BYTES = 3 * 3 * Integer.BYTES;
    private static volatile PowerDisplay remote;
    private static SimpleNetworkWrapper channel;
    private boolean required;
    private int controller;
    private int portable;
    private int wireless;
    private int monitor;
    private Costs portableCosts;
    private Costs wirelessCosts;
    private Costs monitorCosts;

    record Costs(int open, int insertOrCancel, int extractOrCancelAll) {

        void write(ByteBuf out) {
            out.writeInt(open);
            out.writeInt(insertOrCancel);
            out.writeInt(extractOrCancelAll);
        }

        static Costs read(ByteBuf in) {
            int open = in.readInt();
            int first = in.readInt();
            int second = in.readInt();
            return open < 0 || first < 0 || second < 0 ? null : new Costs(open, first, second);
        }
    }

    static void register(SimpleNetworkWrapper wrapper, int discriminator) {
        channel = wrapper;
        PowerDisplay handler = new PowerDisplay();
        wrapper.registerMessage(handler, PowerDisplay.class, discriminator, Side.CLIENT);
        FMLCommonHandler.instance()
            .bus()
            .register(handler);
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP player) channel.sendTo(new PowerDisplay(), player);
    }

    @SubscribeEvent
    public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        remote = null;
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeBoolean(RSEnergy.required());
        out.writeInt((int) RSEnergy.capacity("controller"));
        out.writeInt((int) RSEnergy.capacity("portable_grid"));
        out.writeInt((int) RSEnergy.capacity("wireless_grid"));
        out.writeInt((int) RSEnergy.capacity("wireless_autocrafting_monitor"));
        localCosts("portable_grid").write(out);
        localCosts("wireless_grid").write(out);
        localCosts("wireless_autocrafting_monitor").write(out);
    }

    @Override
    public void fromBytes(ByteBuf in) {
        if (in.readableBytes() != CAPACITY_BYTES && in.readableBytes() != CAPACITY_BYTES + ACTION_BYTES) return;
        required = in.readBoolean();
        controller = in.readInt();
        portable = in.readInt();
        wireless = in.readInt();
        monitor = in.readInt();
        // An older server sent only capacities. Omit the cost hint instead of guessing its settings.
        if (in.isReadable()) {
            portableCosts = Costs.read(in);
            wirelessCosts = Costs.read(in);
            monitorCosts = Costs.read(in);
        }
    }

    @Override
    public IMessage onMessage(PowerDisplay message, MessageContext context) {
        if (context.side.isClient() && message.controller > 0
            && message.portable > 0
            && message.wireless > 0
            && message.monitor > 0) remote = message;
        return null;
    }

    static boolean required() {
        PowerDisplay view = remote;
        return view == null ? RSEnergy.required() : view.required;
    }

    private static Costs localCosts(String id) {
        return switch (id) {
            case "portable_grid" -> new Costs(
                RSEnergy.portableOpen(),
                RSEnergy.portableInsert(),
                RSEnergy.portableExtract());
            case "wireless_grid" -> new Costs(
                RSWireless.openCost(false),
                RSWireless.gridCost(true),
                RSWireless.gridCost(false));
            case "wireless_autocrafting_monitor" -> new Costs(
                RSWireless.openCost(true),
                RSWireless.cancelCost(false),
                RSWireless.cancelCost(true));
            default -> null;
        };
    }

    static Costs costs(String id) {
        PowerDisplay view = remote;
        if (view == null) return localCosts(id);
        return switch (id) {
            case "portable_grid" -> view.portableCosts;
            case "wireless_grid" -> view.wirelessCosts;
            case "wireless_autocrafting_monitor" -> view.monitorCosts;
            default -> null;
        };
    }

    static long capacity(String id) {
        PowerDisplay view = remote;
        if (view == null) return RSEnergy.capacity(id);
        return switch (id) {
            case "controller" -> view.controller;
            case "portable_grid" -> view.portable;
            case "wireless_grid" -> view.wireless;
            case "wireless_autocrafting_monitor" -> view.monitor;
            default -> RSEnergy.capacity(id);
        };
    }
}
