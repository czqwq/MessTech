/* SPDX-License-Identifier: MIT */
package li.cil.oc2.bus;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import li.cil.oc2.Content;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.net.Packets;

/** The server records the actual wrench interaction. A client cannot supply arbitrary world coordinates. */
public final class BusLabel implements IMessage {

    static final int LIMIT = 32;
    private static final Map<EntityPlayerMP, Edit> EDITS = new WeakHashMap<>();
    private static SimpleNetworkWrapper channel;

    private record Edit(WeakReference<DeviceTile> cable, ForgeDirection face, UUID id, long opened) {}

    private String name;
    private ForgeDirection face;
    private UUID id;

    public BusLabel() {}

    static void initialize() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel("oc2:bus");
        channel.registerMessage(Handler.class, BusLabel.class, 0, Side.SERVER);
    }

    static void open(DeviceTile tile, EntityPlayer player, ForgeDirection side) {
        if (tile.getWorldObj().isRemote) {
            GuiBusInterface.show(tile, side);
        } else if (player instanceof EntityPlayerMP mp) {
            EDITS.put(
                mp,
                new Edit(
                    new WeakReference<>(tile),
                    side,
                    BusCable.portId(tile, side),
                    tile.getWorldObj()
                        .getTotalWorldTime()));
        }
    }

    static void send(UUID id, ForgeDirection face, String name) {
        if (!valid(name)) return;
        BusLabel message = new BusLabel();
        message.id = id;
        message.face = face;
        message.name = name;
        channel.sendToServer(message);
    }

    static boolean valid(String name) {
        if (name == null || name.length() > LIMIT) return false;
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) < ' ' || name.charAt(i) > '~') return false;
        }
        return true;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        if (buf.readableBytes() < 17 || buf.readableBytes() > 17 + LIMIT) return;
        id = new UUID(buf.readLong(), buf.readLong());
        face = ForgeDirection.getOrientation(buf.readUnsignedByte());
        if (face == ForgeDirection.UNKNOWN) return;
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        name = new String(bytes, StandardCharsets.US_ASCII);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(id.getMostSignificantBits());
        buf.writeLong(id.getLeastSignificantBits());
        buf.writeByte(face.ordinal());
        buf.writeBytes(name.getBytes(StandardCharsets.US_ASCII));
    }

    private void apply(EntityPlayerMP player) {
        Edit edit = EDITS.get(player);
        if (edit == null || edit.face != face || !edit.id.equals(id)) return;
        EDITS.remove(player);
        DeviceTile tile = edit.cable.get();
        World world = player.worldObj;
        if (tile == null || tile.getWorldObj() != world || world.getTotalWorldTime() - edit.opened > 6000) return;
        ItemStack held = player.getCurrentEquippedItem();
        if (!Content.isWrench(held) || !BusCable.editable(tile, player, face, held)
            || BusCable.at(world, tile.xCoord, tile.yCoord, tile.zCoord) != tile
            || !id.equals(BusCable.portId(tile, face))) return;
        BusCable.rename(tile, face, name);
    }

    public static final class Handler implements IMessageHandler<BusLabel, IMessage> {

        @Override
        public IMessage onMessage(BusLabel message, MessageContext context) {
            if (context.side == Side.SERVER && valid(message.name)) {
                EntityPlayerMP player = context.getServerHandler().playerEntity;
                Packets.queueServer(player, () -> message.apply(player));
            }
            return null;
        }
    }
}
