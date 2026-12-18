package com.GTLeisure.common.network;

import net.minecraft.entity.player.EntityPlayerMP;

import com.GTLeisure.common.wireless.gui.WirelessNetworkPickerGui;
import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * Client to server: open the wireless ME network picker for the binding tool the player carries.
 *
 * <p>
 * The picker is normally opened by right-clicking the air with the tool, but a tool worn in its Baubles accessory slot
 * never sees an item right click, so the picker key bind ({@code WirelessKeyBindings}) sends this packet instead. It
 * lives on GTLeisure's own {@link GTLeisureNetwork#NETWORK} channel, not on MessTech's channel.
 *
 * <p>
 * The picker is built by MUI2 on the server (and mirrored on the client), so it has to be opened on the server thread,
 * not on Netty's.
 */
public class OpenWirelessPickerPacket implements IMessage {

    @Override
    public void fromBytes(ByteBuf buf) {}

    @Override
    public void toBytes(ByteBuf buf) {}

    public static final class Handler implements IMessageHandler<OpenWirelessPickerPacket, IMessage> {

        @Override
        public IMessage onMessage(OpenWirelessPickerPacket message, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            ServerThreadUtil.addScheduledTask(() -> {
                try {
                    WirelessNetworkPickerGui.open(player);
                } catch (IllegalStateException e) {
                    // The server is shutting down, so there is no state left to open a GUI for.
                }
            });
            return null;
        }
    }
}
