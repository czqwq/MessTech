/* SPDX-License-Identifier: MIT */

package li.cil.oc2.filecard;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;
import li.cil.oc2.client.filecard.TransferOverlay;
import li.cil.oc2.net.Packets;

/**
 * One request grants exactly one consecutive chunk. The two directions have distinct discriminators,
 * the same bounds, and no allocation based on the peer's declared whole-file size during decoding.
 */
public abstract class TransferPacket implements IMessage {

    public enum Op {
        ASK_UPLOAD,
        OFFER_DOWNLOAD,
        START_UPLOAD,
        NEXT,
        DATA,
        DONE,
        CANCEL
    }

    public static final class Clientbound extends TransferPacket {
    }

    public static final class Serverbound extends TransferPacket {
    }

    public static final int CHUNK = 16 * 1024;
    public static final long TIMEOUT = TimeUnit.MINUTES.toNanos(2);
    public static final int MAX_NAME_CHARS = 96;
    private static final int MAX_NAME_BYTES = 192;
    // A window ID can be reused. Bind the stream to both its current terminal session and its offer.
    // Mark the format in the opcode so an older client cannot confuse either identifier for a length.
    private static final int VERSION = 0x10;
    private static final int HEADER = 23;
    private static final byte[] EMPTY = new byte[0];
    private static final Op[] OPERATIONS = Op.values();
    private static final Pattern RESERVED = Pattern.compile(
        "(?:con|prn|aux|nul|conin\\$|conout\\$|(?:com|lpt)[0-9¹²³])(?: *\\..*)?|desktop\\.ini|autorun\\.inf|.*\\.(?:lnk|scf|url|website|library-ms|search-ms)");
    private static final Map<EntityPlayerMP, Rate> UPSTREAM = new WeakHashMap<>();
    private static final Rate DOWNSTREAM = new Rate();
    private static SimpleNetworkWrapper channel;

    private Op op;
    private int window;
    private long sessionId;
    private long token;
    private int value;
    private String name;
    private byte[] bytes;

    static void initialize() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("oc2:file");
        channel.registerMessage(TransferPacket::onClient, Clientbound.class, 0, Side.CLIENT);
        channel.registerMessage(TransferPacket::onServer, Serverbound.class, 1, Side.SERVER);
    }

    private static IMessage onClient(Clientbound packet, MessageContext context) {
        if (packet.op() != null && DOWNSTREAM.accept()) Packets.queue(context, () -> display(packet));
        return null;
    }

    @SideOnly(Side.CLIENT)
    private static void display(Clientbound packet) {
        TransferOverlay.receive(packet);
    }

    private static IMessage onServer(Serverbound packet, MessageContext context) {
        if (packet.op() == null) return null;
        EntityPlayerMP player = context.getServerHandler().playerEntity;
        synchronized (UPSTREAM) {
            if (!UPSTREAM.computeIfAbsent(player, ignored -> new Rate())
                .accept()) return null;
        }
        Packets.queueServer(player, () -> Transfers.receive(player, packet));
        return null;
    }

    private static final class Rate {

        private static final int BURST = 40;
        private long previous = System.nanoTime();
        private double credit = BURST;

        synchronized boolean accept() {
            long now = System.nanoTime();
            credit = Math.min(BURST, credit + (now - previous) * 24e-9);
            previous = now;
            if (credit < 1) return false;
            credit--;
            return true;
        }
    }

    static void send(EntityPlayerMP player, int window, long sessionId, long token, Op op, int value, String name,
        byte[] bytes) {
        TransferPacket packet = new Clientbound();
        packet.set(op, window, sessionId, token, value, name, bytes);
        channel.sendTo(packet, player);
    }

    public void reply(Op command, int number, String file, byte[] data) {
        TransferPacket packet = new Serverbound();
        packet.set(command, window, sessionId, token, number, file, data);
        channel.sendToServer(packet);
    }

    void set(Op op, int window, long sessionId, long token, int value, String name, byte[] bytes) {
        this.op = op;
        this.window = window;
        this.sessionId = sessionId;
        this.token = token;
        this.value = value;
        this.name = name;
        this.bytes = bytes == null ? EMPTY : bytes;
    }

    public Op op() {
        return op;
    }

    public int window() {
        return window;
    }

    public boolean belongsTo(int window, long sessionId) {
        return op != null && window == this.window && sessionId != 0 && sessionId == this.sessionId;
    }

    public long token() {
        return token;
    }

    public int value() {
        return value;
    }

    public String name() {
        return name;
    }

    public byte[] bytes() {
        return bytes;
    }

    public boolean chunkAt(int offset, int size) {
        return op == Op.DATA && value == offset && offset <= size && bytes.length == Math.min(CHUNK, size - offset);
    }

    public static byte[] chunk(byte[] file, int offset) {
        return Arrays.copyOfRange(file, offset, Math.min(file.length, offset + CHUNK));
    }

    @Override
    public void toBytes(ByteBuf out) {
        byte[] text = name.getBytes(StandardCharsets.UTF_8);
        out.writeByte(VERSION + op.ordinal());
        out.writeByte(window);
        out.writeLong(sessionId);
        out.writeLong(token);
        out.writeInt(value);
        out.writeByte(text.length);
        out.writeBytes(text);
        out.writeBytes(bytes);
    }

    @Override
    public void fromBytes(ByteBuf in) {
        op = null;
        if (in.readableBytes() < HEADER || in.readableBytes() > HEADER + CHUNK) return;
        int ordinal = in.readUnsignedByte() - VERSION;
        if (ordinal < 0 || ordinal >= OPERATIONS.length) return;
        Op command = OPERATIONS[ordinal];
        boolean server = this instanceof Serverbound;
        if (server && (command == Op.ASK_UPLOAD || command == Op.OFFER_DOWNLOAD || command == Op.DONE)) return;
        if (!server && command == Op.START_UPLOAD) return;
        int window = in.readUnsignedByte();
        long sessionId = in.readLong();
        long token = in.readLong();
        int value = in.readInt();
        int count = in.readUnsignedByte();
        if (sessionId == 0 || token == 0 || count > MAX_NAME_BYTES || count > in.readableBytes()) return;
        if (value < 0 || value > FileCard.MAX_SIZE) return;
        if ((command == Op.ASK_UPLOAD || command == Op.CANCEL || command == Op.DONE) && value != 0) return;
        boolean hasName = command == Op.OFFER_DOWNLOAD || command == Op.START_UPLOAD;
        if (hasName != (count != 0)) return;
        String text = "";
        if (hasName) {
            byte[] raw = new byte[count];
            in.readBytes(raw);
            text = new String(raw, StandardCharsets.UTF_8);
            if (!validName(text)) return;
        }
        if (command != Op.DATA && in.isReadable()) return;
        if (in.readableBytes() > FileCard.MAX_SIZE - value) return;
        byte[] data = EMPTY;
        if (in.isReadable()) {
            data = new byte[in.readableBytes()];
            in.readBytes(data);
        }
        set(command, window, sessionId, token, value, text, data);
    }

    static String basename(String path) {
        if (path == null || path.length() > 1024) throw new IllegalArgumentException("invalid file name");
        String base = path.substring(path.lastIndexOf('/') + 1);
        if (!validName(base)) throw new IllegalArgumentException("invalid file name");
        return base;
    }

    /** A single visible file name on both Windows and Unix. No alternate streams, escapes, or controls. */
    public static boolean validName(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_NAME_CHARS) return false;
        if (name.startsWith(".") || name.endsWith(".") || !name.equals(name.trim())) return false;
        if (name.getBytes(StandardCharsets.UTF_8).length > MAX_NAME_BYTES) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!Character.isLetterOrDigit(c) && " _-+.,()[]@!#（）【】《》、，。「」『』·—".indexOf(c) < 0) return false;
        }
        return !RESERVED.matcher(name.toLowerCase(Locale.ROOT))
            .matches();
    }
}
