package com.MessTech.common.machine.steam;

import java.math.BigInteger;
import java.util.UUID;

import net.minecraft.client.Minecraft;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

/** One server sample or an explicit reset on unequip. A zero balance is still an active network. */
public final class MTSteamGogglesPacket implements IMessage {

    UUID network;
    BigInteger litres;
    long tick;

    public MTSteamGogglesPacket() {}

    MTSteamGogglesPacket(UUID network, BigInteger litres, long tick) {
        this.network = network;
        this.litres = litres;
        this.tick = tick;
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeLong(tick);
        buffer.writeBoolean(network != null);
        if (network == null) return;
        buffer.writeLong(network.getMostSignificantBits());
        buffer.writeLong(network.getLeastSignificantBits());
        buffer.writeBytes(litres.toByteArray());
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        tick = buffer.readLong();
        if (!buffer.readBoolean()) {
            network = null;
            litres = BigInteger.ZERO;
            return;
        }
        network = new UUID(buffer.readLong(), buffer.readLong());
        // The FML frame delimits the unsigned balance without narrowing it to a long.
        byte[] magnitude = new byte[buffer.readableBytes()];
        buffer.readBytes(magnitude);
        litres = new BigInteger(1, magnitude);
    }

    public static final class Handler implements IMessageHandler<MTSteamGogglesPacket, IMessage> {

        @Override
        public IMessage onMessage(MTSteamGogglesPacket sample, MessageContext context) {
            if (context.side.isClient()) Client.accept(sample, context);
            return null;
        }
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {

        private static void accept(MTSteamGogglesPacket sample, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.func_152344_a(() -> {
                // A queued packet from a disconnected server must never seed the next save's history.
                if (mc.theWorld == null || mc.getNetHandler() != context.netHandler) return;
                MTSteamGogglesHud.receive(sample.network, sample.litres, sample.tick);
            });
        }
    }
}
