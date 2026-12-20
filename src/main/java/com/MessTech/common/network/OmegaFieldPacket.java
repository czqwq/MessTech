package com.MessTech.common.network;

import net.minecraft.client.Minecraft;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.client.render.MTOmegaColliderRenderer;
import com.MessTech.common.machine.MTOmegaHadronCollider;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import io.netty.buffer.ByteBuf;

/** A player at the far detector can be 258 blocks from the GT controller and never receive its chunk. */
public final class OmegaFieldPacket implements IMessage {

    public static final int INTERVAL = 60;
    public static final int OFFSET = 129;
    public static final int ACCELERATING = 1, COLLIDING = 2, AUTO_RETURN = 4, CRAFTING = 8;
    public static final int RUNNING = ACCELERATING | COLLIDING | CRAFTING;

    private int dimension, x, y, z, flags, lanes;
    private ForgeDirection back;

    public OmegaFieldPacket() {}

    private OmegaFieldPacket(int dimension, IGregTechTileEntity tile, ForgeDirection back, int flags, int lanes) {
        this.dimension = dimension;
        this.x = tile.getXCoord();
        this.y = tile.getYCoord();
        this.z = tile.getZCoord();
        this.back = back;
        this.flags = flags;
        this.lanes = lanes;
    }

    /** Per-controller transient state. Send a final clear on stop and no traffic while idle. */
    public static final class Sync {

        private int lastFlags, lastLanes;
        private long nextUpdate;

        public void tick(MTOmegaHadronCollider controller, int flags) {
            IGregTechTileEntity tile = controller.getBaseMetaTileEntity();
            if (tile == null || !tile.isServerSide()) return;
            // Auto-return may stay selected independently of the machine's working state.
            if ((flags & RUNNING) == 0) flags = 0;
            int lanes = 0;
            if ((flags & AUTO_RETURN) != 0) {
                for (int i = 0; i < 8; i++) {
                    if (controller.isAutoReturn(i)) lanes |= 1 << i;
                }
            }
            long tick = tile.getTimer();
            if (flags == lastFlags && lanes == lastLanes && (flags == 0 || tick < nextUpdate)) return;
            lastFlags = flags;
            lastLanes = lanes;
            nextUpdate = tick + INTERVAL;
            ForgeDirection back = controller.getExtendedFacing()
                .getRelativeBackInWorld();
            int x = tile.getXCoord() + OFFSET * back.offsetX;
            int y = tile.getYCoord();
            int z = tile.getZCoord() + OFFSET * back.offsetZ;
            int dim = tile.getWorld().provider.dimensionId;
            MTNetwork.NETWORK.sendToAllAround(
                new OmegaFieldPacket(dim, tile, back, flags, lanes),
                new NetworkRegistry.TargetPoint(dim, x + 0.5, y + 0.5, z + 0.5, 288));
        }
    }

    @Override
    public void toBytes(ByteBuf buffer) {
        buffer.writeInt(dimension);
        buffer.writeInt(x);
        buffer.writeInt(y);
        buffer.writeInt(z);
        buffer.writeByte(back.ordinal());
        buffer.writeByte(flags);
        buffer.writeByte(lanes);
    }

    @Override
    public void fromBytes(ByteBuf buffer) {
        dimension = buffer.readInt();
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        back = ForgeDirection.getOrientation(buffer.readUnsignedByte());
        flags = buffer.readUnsignedByte();
        lanes = buffer.readUnsignedByte();
    }

    public static final class Handler implements IMessageHandler<OmegaFieldPacket, IMessage> {

        @Override
        public IMessage onMessage(OmegaFieldPacket packet, MessageContext context) {
            if (context.side.isClient()) Client.accept(packet, context);
            return null;
        }
    }

    @SideOnly(Side.CLIENT)
    private static final class Client {

        static void accept(OmegaFieldPacket packet, MessageContext context) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.func_152344_a(() -> {
                if (mc.theWorld == null || mc.getNetHandler() != context.netHandler
                    || mc.theWorld.provider.dimensionId != packet.dimension) return;
                MTOmegaColliderRenderer
                    .receive(mc.theWorld, packet.x, packet.y, packet.z, packet.back, packet.flags, packet.lanes);
            });
        }
    }
}
