/* SPDX-License-Identifier: MIT */

package li.cil.oc2.sound;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import li.cil.oc2.MachineHost;
import li.cil.oc2.net.Packets;

/** Server-to-client only. The client supplies the playback callback to keep LWJGL off dedicated servers. */
public final class SoundMessage implements IMessage, IMessageHandler<SoundMessage, IMessage> {

    static final int HEADER_BYTES = 5 * Integer.BYTES + Short.BYTES + 1;
    private static volatile Receiver receiver;

    private int dimension;
    private int stream;
    private int x;
    private int y;
    private int z;
    private int rate;
    private byte[] samples;

    public SoundMessage() {}

    SoundMessage(MachineHost host, int stream, SoundStream.Frame frame) {
        dimension = host.world().provider.dimensionId;
        this.stream = stream;
        x = host.x();
        y = host.y();
        z = host.z();
        rate = frame.rate;
        samples = frame.data;
    }

    public static void setReceiver(Receiver value) {
        receiver = value;
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        samples = null;
        if (buffer.readableBytes() < HEADER_BYTES - 1) return;
        dimension = buffer.readInt();
        stream = buffer.readInt();
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        rate = buffer.readUnsignedShort();
        int length = buffer.readableBytes();
        if (rate == 0 && length == 0) {
            samples = SoundStream.Frame.STOP.data;
        } else if (SoundStream.supports(rate) && length > 0 && length <= rate / 4) {
            samples = new byte[length];
            buffer.readBytes(samples);
        }
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(dimension);
        buffer.writeInt(stream);
        buffer.writeInt(x);
        buffer.writeInt(y);
        buffer.writeInt(z);
        buffer.writeShort(rate);
        buffer.writeBytes(samples);
    }

    @Override
    public IMessage onMessage(SoundMessage message, MessageContext context) {
        Receiver sink = receiver;
        if (context.side.isClient() && sink != null && message.samples != null) {
            Packets.queue(
                context,
                () -> sink.receive(
                    message.dimension,
                    message.stream,
                    message.x,
                    message.y,
                    message.z,
                    message.rate,
                    message.samples));
        }
        return null;
    }

    public interface Receiver {

        void receive(int dimension, int stream, int x, int y, int z, int rate, byte[] samples);
    }
}
