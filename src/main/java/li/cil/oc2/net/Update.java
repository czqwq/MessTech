package li.cil.oc2.net;

import java.nio.charset.StandardCharsets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** One server-to-client channel keeps admission, snapshots and subsequent terminal output in order. */
public final class Update implements IMessage {

    static final int MAX_FRAME = 28 * 1024;
    static final int SETTINGS = 0;
    static final int STATUS = 1;
    static final int SNAPSHOT = 2;
    static final int DELTA = 3;
    static final int HISTORY = 4;
    static final int CHECKPOINT = 5;
    static final int COSTS = 6;
    private static final int MAX_ERROR = 192;

    record Status(int mode, boolean running, boolean starting, boolean connected, int energy, int capacity,
        int consumption, int address, int baudRate, String error) {

        void write(ByteBuf out) {
            int flags = (running ? 1 : 0) | (starting ? 2 : 0) | (connected ? 4 : 0);
            out.writeByte(mode)
                .writeByte(flags)
                .writeInt(energy)
                .writeInt(capacity)
                .writeInt(consumption);
            out.writeByte(address)
                .writeInt(baudRate);
            byte[] key = error.getBytes(StandardCharsets.UTF_8);
            if (key.length <= MAX_ERROR) out.writeBytes(key);
        }

        static Status read(ByteBuf in) {
            if (in.readableBytes() < 19 || in.readableBytes() > 19 + MAX_ERROR) return null;
            int mode = in.readUnsignedByte();
            int flags = in.readUnsignedByte();
            if (mode > 5 || flags > 7) return null;
            return new Status(
                mode,
                (flags & 1) != 0,
                (flags & 2) != 0,
                (flags & 4) != 0,
                in.readInt(),
                in.readInt(),
                in.readInt(),
                in.readUnsignedByte(),
                in.readInt(),
                in.toString(StandardCharsets.UTF_8));
        }
    }

    int kind;
    boolean linux;
    int[] settings;
    DisplayConfig.Costs costs;
    int dimension;
    int window;
    long token;
    Status status;
    int sequence;
    int x, y, z;
    byte[] bytes;
    boolean valid;

    public Update() {}

    Update(int kind, int dimension, int window, long token) {
        this.kind = kind;
        this.dimension = dimension;
        this.window = window;
        this.token = token;
    }

    @Override
    public void fromBytes(ByteBuf in) {
        valid = false;
        if (!in.isReadable()) return;
        kind = in.readUnsignedByte();
        if (kind == COSTS) {
            costs = DisplayConfig.Costs.read(in);
            if (costs == null) return;
        } else if (kind == SETTINGS) {
            if (in.readableBytes() != 1 + DisplayConfig.COUNT * 4) return;
            linux = in.readBoolean();
            settings = new int[DisplayConfig.COUNT];
            for (int i = 0; i < settings.length; i++) {
                settings[i] = in.readInt();
                if (settings[i] <= 0) return;
            }
        } else {
            if (in.readableBytes() < 13) return;
            dimension = in.readInt();
            window = in.readUnsignedByte();
            token = in.readLong();
            if (token == 0) return;
            if (kind == STATUS) {
                status = Status.read(in);
                if (window == 0 || status == null) return;
            } else if (kind == HISTORY) {
                if (window == 0 || in.readableBytes() > MAX_FRAME) return;
                bytes = new byte[in.readableBytes()];
                in.readBytes(bytes);
            } else if (kind == SNAPSHOT || kind == DELTA || kind == CHECKPOINT) {
                // World displays carry sequence + XYZ. GUI frames carry only the sequence.
                if (in.readableBytes() < (window == 0 ? 16 : 4)) return;
                sequence = in.readInt();
                if (window == 0) {
                    x = in.readInt();
                    y = in.readInt();
                    z = in.readInt();
                }
                if (kind == CHECKPOINT) {
                    valid = !in.isReadable();
                    return;
                }
                if (!in.isReadable() || in.readableBytes() > MAX_FRAME) return;
                bytes = new byte[in.readableBytes()];
                in.readBytes(bytes);
            } else {
                return;
            }
        }
        valid = true;
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeByte(kind);
        if (kind == COSTS) {
            costs.write(out);
            return;
        }
        if (kind == SETTINGS) {
            out.writeBoolean(linux);
            for (int value : settings) out.writeInt(value);
            return;
        }
        out.writeInt(dimension)
            .writeByte(window)
            .writeLong(token);
        if (kind == STATUS) {
            status.write(out);
        } else if (kind == HISTORY) {
            out.writeBytes(bytes);
        } else {
            out.writeInt(sequence);
            if (window == 0) out.writeInt(x)
                .writeInt(y)
                .writeInt(z);
            if (kind != CHECKPOINT) out.writeBytes(bytes);
        }
    }

    public static final class Handler implements IMessageHandler<Update, IMessage> {

        @Override
        public IMessage onMessage(Update message, MessageContext context) {
            if (message.valid && context.side.isClient()) {
                Packets.queue(context, () -> ClientDisplays.receive(message));
            }
            return null;
        }
    }
}
