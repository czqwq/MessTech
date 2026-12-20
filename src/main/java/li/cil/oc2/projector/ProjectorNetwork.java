/* SPDX-License-Identifier: MIT */

package li.cil.oc2.projector;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.net.Packets;

/** The only client request is a short lease on a loaded, nearby, public display. */
public final class ProjectorNetwork {

    private static final int HEADER_BYTES = 4 * Integer.BYTES + Long.BYTES;
    private static SimpleNetworkWrapper channel;
    private static Receiver receiver;

    private ProjectorNetwork() {}

    static void initialize() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("oc2:projector");
        channel.registerMessage(Watch.class, Watch.class, 0, Side.SERVER);
        channel.registerMessage(Band.class, Band.class, 1, Side.CLIENT);
    }

    public static void onFrame(Receiver clientReceiver) {
        receiver = clientReceiver;
    }

    public static void watch(DeviceTile tile, long session, int[] seen) {
        if (session > 0 && seen.length == Framebuffer.BAND_COUNT) {
            channel.sendToServer(new Watch(tile, session, seen));
        }
    }

    static int send(DeviceTile tile, long session, int index, int revision, byte[] payload, EntityPlayerMP player) {
        channel.sendTo(new Band(tile, session, index, revision, payload), player);
        return payload.length + HEADER_BYTES + 1 + Integer.BYTES + 1;
    }

    @FunctionalInterface
    public interface Receiver {

        void receive(int dimension, int x, int y, int z, long session, int band, int revision, byte[] payload);
    }

    private abstract static class Header implements IMessage {

        int dimension, x, y, z;
        long session;

        Header() {}

        Header(DeviceTile tile, long session) {
            dimension = tile.getWorldObj().provider.dimensionId;
            x = tile.xCoord;
            y = tile.yCoord;
            z = tile.zCoord;
            this.session = session;
        }

        final void readHeader(ByteBuf buf) {
            dimension = buf.readInt();
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            session = buf.readLong();
        }

        final void writeHeader(ByteBuf buf) {
            buf.writeInt(dimension)
                .writeInt(x)
                .writeInt(y)
                .writeInt(z)
                .writeLong(session);
        }
    }

    public static final class Watch extends Header implements IMessageHandler<Watch, IMessage> {

        private int[] seen;

        public Watch() {}

        Watch(DeviceTile tile, long session, int[] seen) {
            super(tile, session);
            this.seen = seen.clone();
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            if (buf.readableBytes() != HEADER_BYTES + Integer.BYTES * Framebuffer.BAND_COUNT) return;
            readHeader(buf);
            seen = new int[Framebuffer.BAND_COUNT];
            for (int i = 0; i < seen.length; i++) seen[i] = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            writeHeader(buf);
            for (int revision : seen) buf.writeInt(revision);
        }

        @Override
        public IMessage onMessage(Watch message, MessageContext context) {
            if (message.seen != null && message.session > 0) {
                EntityPlayerMP player = context.getServerHandler().playerEntity;
                Packets.queueServer(player, () -> message.subscribe(player));
            }
            return null;
        }

        private void subscribe(EntityPlayerMP player) {
            World world = player.worldObj;
            if (world == null || dimension != world.provider.dimensionId
                || player.isDead
                || player.getDistanceSq(x + 0.5, y + 0.5, z + 0.5) > ProjectorStreams.WATCH_DISTANCE_SQUARED
                || !world.blockExists(x, y, z)) return;
            if (world.getTileEntity(x, y, z) instanceof DeviceTile tile) {
                ProjectorStreams.watch(tile, session, player, seen);
            }
        }
    }

    public static final class Band extends Header implements IMessageHandler<Band, IMessage> {

        private int index;
        private int revision;
        private byte[] payload;

        public Band() {}

        Band(DeviceTile tile, long session, int index, int revision, byte[] payload) {
            super(tile, session);
            this.index = index;
            this.revision = revision;
            this.payload = payload;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            int length = buf.readableBytes() - HEADER_BYTES - 1 - Integer.BYTES;
            if (length <= 0 || length > Framebuffer.BAND_SIZE) return;
            readHeader(buf);
            index = buf.readUnsignedByte();
            revision = buf.readInt();
            if (index >= Framebuffer.BAND_COUNT || revision == 0 || session <= 0) return;
            payload = new byte[length];
            buf.readBytes(payload);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            writeHeader(buf);
            buf.writeByte(index)
                .writeInt(revision)
                .writeBytes(payload);
        }

        @Override
        public IMessage onMessage(Band message, MessageContext context) {
            if (message.payload != null) Packets.queue(context, message::deliver);
            return null;
        }

        private void deliver() {
            if (receiver != null) receiver.receive(dimension, x, y, z, session, index, revision, payload);
        }
    }
}
