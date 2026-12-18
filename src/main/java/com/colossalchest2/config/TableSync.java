package com.colossalchest2.config;

import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayerMP;

import com.colossalchest2.ColossalChests;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** The server keeps its own tables even when a client shares the JVM. */
public final class TableSync implements IMessage, IMessageHandler<TableSync, IMessage> {

    private static volatile TableSync remote;
    private ChestTables tables;
    private int slots;

    public static ChestTables view() {
        TableSync current = remote;
        return current == null ? ChestTables.local() : current.tables;
    }

    public static int slotLimit() {
        TableSync current = remote;
        return current == null ? ColossalChests.maxSlots : current.slots;
    }

    @SubscribeEvent
    public void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.player instanceof EntityPlayerMP player) ColossalChests.sendTo(player, new TableSync());
    }

    @SubscribeEvent
    public void disconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        remote = null;
    }

    public void toBytes(ByteBuf out) {
        byte[] data = ChestTables.local()
            .encode()
            .getBytes(StandardCharsets.UTF_8);
        out.writeByte(ColossalChests.maxSlots);
        out.writeInt(data.length);
        out.writeBytes(data);
    }

    public void fromBytes(ByteBuf in) {
        slots = in.readUnsignedByte();
        int length = in.readInt();
        if (length < 0 || length > 1024 * 1024 || length > in.readableBytes() || slots < 1 || slots > 108)
            throw new IllegalArgumentException("Invalid chest table size");
        byte[] data = new byte[length];
        in.readBytes(data);
        tables = ChestTables.decode(new String(data, StandardCharsets.UTF_8));
    }

    public IMessage onMessage(TableSync message, MessageContext context) {
        remote = message;
        return null;
    }
}
