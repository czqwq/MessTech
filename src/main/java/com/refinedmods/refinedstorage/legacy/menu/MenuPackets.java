package com.refinedmods.refinedstorage.legacy.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Ordered, per-window transport. A partial response lives only as long as its originating container. */
public final class MenuPackets {

    // Vanilla C17/S3F have a 32767-byte payload ceiling, including the FML discriminator and our header.
    static final int PART = 24 * 1024;
    private static final int HEADER = 22;
    private static final int MAX_ACTION = 64;

    private MenuPackets() {}

    static void send(RSContainer menu, int sequence, String action, NBTTagCompound payload) {
        if (!validAction(action)) return;
        EntityPlayer player = menu.context.player;
        boolean request = player.worldObj.isRemote;
        int limit = request ? MenuNbt.REQUEST_LIMIT : MenuNbt.UPDATE_LIMIT;
        byte[] raw;
        try {
            raw = MenuNbt.encode(payload, limit);
        } catch (IOException | RuntimeException invalid) {
            RefinedStorage.LOG.warn("Cannot encode Refined Storage menu action {}", action, invalid);
            return;
        }
        byte[] packed = MenuNbt.pack(raw);
        for (int offset = 0; offset < packed.length; offset += PART) {
            Frame frame = request ? new Request() : new Update();
            frame.session = menu.context.session;
            frame.window = menu.windowId;
            frame.sequence = sequence;
            frame.action = action;
            frame.offset = offset;
            frame.total = packed.length;
            frame.expected = raw.length;
            frame.bytes = packed;
            if (request) RSMenu.channel.sendToServer(frame);
            else RSMenu.channel.sendTo(frame, (EntityPlayerMP) player);
        }
    }

    private static boolean validAction(String action) {
        if (action == null || action.isEmpty() || action.length() > MAX_ACTION) return false;
        for (int i = 0; i < action.length(); i++) {
            char c = action.charAt(i);
            if (c < 33 || c > 126) return false;
        }
        return true;
    }

    public abstract static class Frame implements IMessage {

        final int limit;
        int window;
        int session;
        int sequence;
        String action;
        int expected;
        int total;
        int offset;
        byte[] bytes;

        Frame(int limit) {
            this.limit = limit;
        }

        @Override
        public final void toBytes(ByteBuf out) {
            out.writeInt(session);
            out.writeByte(window);
            out.writeInt(sequence);
            out.writeInt(expected);
            out.writeInt(total);
            out.writeInt(offset);
            out.writeByte(action.length());
            out.writeBytes(action.getBytes(StandardCharsets.US_ASCII));
            out.writeBytes(bytes, offset, Math.min(PART, total - offset));
        }

        @Override
        public final void fromBytes(ByteBuf in) {
            if (in.readableBytes() < HEADER + 2 || in.readableBytes() > HEADER + MAX_ACTION + PART) return;
            session = in.readInt();
            window = in.readUnsignedByte();
            sequence = in.readInt();
            expected = in.readInt();
            total = in.readInt();
            offset = in.readInt();
            int length = in.readUnsignedByte();
            if (window == 0 || session <= 0
                || sequence <= 0
                || expected < 4
                || expected > limit
                || total <= 0
                || total > expected
                || offset < 0
                || offset >= total
                || offset % PART != 0
                || length == 0
                || length > MAX_ACTION
                || in.readableBytes() != length + Math.min(PART, total - offset)) return;
            action = in.toString(in.readerIndex(), length, StandardCharsets.US_ASCII);
            if (!validAction(action)) return;
            in.skipBytes(length);
            bytes = new byte[in.readableBytes()];
            in.readBytes(bytes);
        }
    }

    public static final class Request extends Frame {

        public Request() {
            super(MenuNbt.REQUEST_LIMIT);
        }
    }

    public static final class Update extends Frame {

        public Update() {
            super(MenuNbt.UPDATE_LIMIT);
        }
    }

    public static final class RequestHandler implements IMessageHandler<Request, IMessage> {

        @Override
        public IMessage onMessage(Request frame, MessageContext context) {
            if (frame.bytes == null || !context.side.isServer()) return null;
            EntityPlayerMP player = context.getServerHandler().playerEntity;
            try {
                ServerThreadUtil.addScheduledTask(() -> {
                    if (player.playerNetServerHandler != context.netHandler
                        || !player.playerNetServerHandler.netManager.isChannelOpen()
                        || context.getServerHandler().playerEntity != player) return;
                    if (player.openContainer instanceof RSContainer container) container.accept(frame, player);
                });
            } catch (IllegalStateException stopped) {
                // GTNHLib has already detached the server and its worlds.
            }
            return null;
        }
    }

    public static final class UpdateHandler implements IMessageHandler<Update, IMessage> {

        @Override
        public IMessage onMessage(Update frame, MessageContext context) {
            if (frame.bytes != null && context.side.isClient()) ClientMenus.update(context.netHandler, frame);
            return null;
        }
    }

    static final class Inbox {

        private int sequence;
        private String action;
        private int expected;
        private byte[] pending;
        private int next;
        private int tick = -1;
        private int messages;
        private int rawBytes;

        NBTTagCompound accept(Frame frame, EntityPlayer player) {
            if (frame.bytes == null
                || frame.limit != (player.worldObj.isRemote ? MenuNbt.UPDATE_LIMIT : MenuNbt.REQUEST_LIMIT)) {
                return null;
            }
            if (frame.offset == 0) {
                if (frame.sequence <= sequence) return null;
                if (!player.worldObj.isRemote) {
                    if (player.ticksExisted != tick) {
                        tick = player.ticksExisted;
                        messages = 0;
                        rawBytes = 0;
                    }
                    if (++messages > 48 || (rawBytes += frame.expected) > 4 * MenuNbt.REQUEST_LIMIT) return null;
                }
                sequence = frame.sequence;
                action = frame.action;
                expected = frame.expected;
                pending = new byte[frame.total];
                next = 0;
            }
            if (pending == null || next != frame.offset
                || sequence != frame.sequence
                || expected != frame.expected
                || pending.length != frame.total
                || !action.equals(frame.action)) return null;
            System.arraycopy(frame.bytes, 0, pending, next, frame.bytes.length);
            next += frame.bytes.length;
            if (next != pending.length) return null;
            byte[] complete = pending;
            pending = null;
            try {
                return MenuNbt.decode(complete, expected, frame.limit);
            } catch (IOException | RuntimeException invalid) {
                return null;
            }
        }
    }
}
