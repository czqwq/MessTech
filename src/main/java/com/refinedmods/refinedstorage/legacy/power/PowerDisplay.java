package com.refinedmods.refinedstorage.legacy.power;

import net.minecraft.entity.player.EntityPlayerMP;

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

    private static volatile PowerDisplay remote;
    private static SimpleNetworkWrapper channel;
    private boolean required;
    private int controller;
    private int portable;
    private int wireless;
    private int monitor;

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
    }

    @Override
    public void fromBytes(ByteBuf in) {
        if (in.readableBytes() != 17) return;
        required = in.readBoolean();
        controller = in.readInt();
        portable = in.readInt();
        wireless = in.readInt();
        monitor = in.readInt();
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
