package com.MessTech.common.network;

import com.MessTech.init.MessTech;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

public final class AngelWingsFlightPacket implements IMessage {

    private int entityId;
    private boolean flying;

    public AngelWingsFlightPacket() {}

    public AngelWingsFlightPacket(int entityId, boolean flying) {
        this.entityId = entityId;
        this.flying = flying;
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(entityId);
        buffer.writeBoolean(flying);
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        entityId = buffer.readInt();
        flying = buffer.readBoolean();
    }

    public static final class Handler implements IMessageHandler<AngelWingsFlightPacket, IMessage> {

        @Override
        public IMessage onMessage(AngelWingsFlightPacket message, MessageContext context) {
            MessTech.proxy.updateAngelWingsFlight(message.entityId, message.flying);
            return null;
        }
    }
}
