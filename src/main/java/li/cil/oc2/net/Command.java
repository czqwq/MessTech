/* SPDX-License-Identifier: MIT */

package li.cil.oc2.net;

import java.util.BitSet;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * The only request containing coordinates is a read-only subscription to a nearby display.
 * All mutable targets are selected by the server's currently open container.
 */
public final class Command implements IMessage {

    static final int MAX_INPUT = 4096;
    static final int MAX_KEY = 767;
    static final int MAX_PRESSED = 32;
    static final int POWER = 0;
    static final int SWITCH = 1;
    static final int INPUT = 2;
    static final int KEY = 3;
    static final int CONFIGURE = 4;
    static final int RESYNC = 5;
    static final int WATCH = 6;
    static final int HISTORY = 7;
    static final int KEY_STATE = 8;

    int operation;
    int dimension;
    int window;
    long token;
    long oldestLine;
    int a, b, c;
    byte[] bytes;
    BitSet keys;
    boolean valid;

    public Command() {}

    Command(int operation, int dimension, int window, long token) {
        this.operation = operation;
        this.dimension = dimension;
        this.window = window;
        this.token = token;
    }

    @Override
    public void fromBytes(ByteBuf in) {
        valid = false;
        if (in.readableBytes() < 14 || in.readableBytes() > 14 + MAX_INPUT) return;
        operation = in.readUnsignedByte();
        dimension = in.readInt();
        window = in.readUnsignedByte();
        token = in.readLong();
        if (token == 0 || (operation == WATCH) != (window == 0)) return;
        int size = in.readableBytes();
        switch (operation) {
            case POWER -> {
                if (size != 1) return;
                a = in.readUnsignedByte();
                if (a >= Packets.Action.values().length) return;
            }
            case SWITCH, RESYNC -> {
                if (size != 0) return;
            }
            case INPUT -> {
                if (size < 1) return;
                bytes = new byte[size];
                in.readBytes(bytes);
            }
            case KEY -> {
                if (size != 3) return;
                a = in.readUnsignedShort();
                b = in.readUnsignedByte();
                if (a < 1 || a > MAX_KEY || b > 1) return;
            }
            case KEY_STATE -> {
                if (size > MAX_KEY / 8 + 1) return;
                byte[] bitmap = new byte[size];
                in.readBytes(bitmap);
                keys = BitSet.valueOf(bitmap);
                if (keys.get(0) || keys.length() > MAX_KEY + 1 || keys.cardinality() > MAX_PRESSED) return;
            }
            case CONFIGURE -> {
                if (size != 5) return;
                a = in.readUnsignedByte();
                b = in.readInt();
                if (a > 254 || b < 300 || b > 115200) return;
            }
            case WATCH -> {
                if (size != 9) return;
                a = in.readInt();
                b = in.readUnsignedByte();
                c = in.readInt();
            }
            case HISTORY -> {
                if (size != 8) return;
                oldestLine = in.readLong();
                if (oldestLine <= 0) return;
            }
            default -> {
                return;
            }
        }
        valid = true;
    }

    @Override
    public void toBytes(ByteBuf out) {
        out.writeByte(operation)
            .writeInt(dimension)
            .writeByte(window)
            .writeLong(token);
        switch (operation) {
            case POWER -> out.writeByte(a);
            case INPUT -> out.writeBytes(bytes);
            case KEY -> out.writeShort(a)
                .writeByte(b);
            case KEY_STATE -> out.writeBytes(keys.toByteArray());
            case CONFIGURE -> out.writeByte(a)
                .writeInt(b);
            case WATCH -> out.writeInt(a)
                .writeByte(b)
                .writeInt(c);
            case HISTORY -> out.writeLong(oldestLine);
            case SWITCH, RESYNC -> {}
            default -> throw new IllegalArgumentException("Invalid OC2 command");
        }
    }

    public static final class Handler implements IMessageHandler<Command, IMessage> {

        @Override
        public IMessage onMessage(Command message, MessageContext context) {
            if (message.valid && context.side.isServer()) {
                EntityPlayerMP player = context.getServerHandler().playerEntity;
                Packets.queueServer(player, () -> {
                    if (message.dimension != player.dimension) return;
                    if (message.operation == WATCH) {
                        Displays.watch(player, message);
                    } else if (player.openContainer instanceof Session session) {
                        session.handle(player, message);
                    }
                });
            }
            return null;
        }
    }
}
