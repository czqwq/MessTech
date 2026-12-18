package com.MessTech.common.conduit;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.MessTech.common.network.base.ServerboundPacket;
import com.enderio.core.common.util.DyeColor;
import com.gtnewhorizon.gtnhlib.util.ServerThreadUtil;

import cpw.mods.fml.common.network.ByteBufUtils;
import crazypants.enderio.conduit.ConnectionMode;
import crazypants.enderio.conduit.IConduitBundle;
import crazypants.enderio.conduit.gui.ExternalConnectionContainer;
import crazypants.enderio.machine.RedstoneControlMode;
import io.netty.buffer.ByteBuf;
import thaumcraft.api.aspects.Aspect;

public class MTEssentiaConnectionPacket extends ServerboundPacket {

    private int x;
    private int y;
    private int z;
    private int side;
    private int mode;
    private MTEssentiaPortSettings settings;
    private boolean valid;

    public MTEssentiaConnectionPacket() {}

    public MTEssentiaConnectionPacket(MTEnderEssentiaConduit conduit, ForgeDirection side) {
        TileEntity tile = conduit.getBundle()
            .getEntity();
        x = tile.xCoord;
        y = tile.yCoord;
        z = tile.zCoord;
        this.side = side.ordinal();
        this.mode = conduit.getConnectionMode(side)
            .ordinal();
        settings = MTEssentiaPortSettings.read(
            conduit.port(side)
                .write());
    }

    @Override
    protected void read(ByteBuf buffer) {
        x = buffer.readInt();
        y = buffer.readInt();
        z = buffer.readInt();
        side = buffer.readUnsignedByte();
        mode = buffer.readUnsignedByte();
        int redstone = buffer.readUnsignedByte();
        int color = buffer.readUnsignedByte();
        int inputColor = buffer.readUnsignedByte();
        int outputColor = buffer.readUnsignedByte();
        valid = redstone < RedstoneControlMode.VALUES.length && color < DyeColor.VALUES.length
            && inputColor < DyeColor.VALUES.length
            && outputColor < DyeColor.VALUES.length;
        settings = new MTEssentiaPortSettings();
        if (!valid) return;
        settings.redstone = RedstoneControlMode.VALUES[redstone];
        settings.signalColor = DyeColor.VALUES[color];
        settings.inputColor = DyeColor.VALUES[inputColor];
        settings.outputColor = DyeColor.VALUES[outputColor];
        settings.inputBlacklist = buffer.readBoolean();
        settings.outputBlacklist = buffer.readBoolean();
        for (int i = 0; i < MTEssentiaPortSettings.FILTER_SIZE; i++) {
            settings.input[i] = Aspect.getAspect(ByteBufUtils.readUTF8String(buffer));
            settings.output[i] = Aspect.getAspect(ByteBufUtils.readUTF8String(buffer));
        }
    }

    @Override
    protected void write(ByteBuf buffer) {
        buffer.writeInt(x)
            .writeInt(y)
            .writeInt(z)
            .writeByte(side)
            .writeByte(mode)
            .writeByte(settings.redstone.ordinal())
            .writeByte(settings.signalColor.ordinal())
            .writeByte(settings.inputColor.ordinal())
            .writeByte(settings.outputColor.ordinal())
            .writeBoolean(settings.inputBlacklist)
            .writeBoolean(settings.outputBlacklist);
        for (int i = 0; i < MTEssentiaPortSettings.FILTER_SIZE; i++) {
            ByteBufUtils.writeUTF8String(buffer, settings.input[i] == null ? "" : settings.input[i].getTag());
            ByteBufUtils.writeUTF8String(buffer, settings.output[i] == null ? "" : settings.output[i].getTag());
        }
    }

    @Override
    public void handleServer(EntityPlayerMP player) {
        ServerThreadUtil.addScheduledTask(() -> {
            if (!valid || side >= 6
                || mode >= ConnectionMode.NOT_SET.ordinal()
                || !(player.openContainer instanceof ExternalConnectionContainer)
                || !player.openContainer.canInteractWith(player)
                || player.getDistanceSq(x + 0.5, y + 0.5, z + 0.5) > 64
                || !player.worldObj.blockExists(x, y, z)
                || !player.canPlayerEdit(x, y, z, side, player.getHeldItem())) return;
            TileEntity tile = player.worldObj.getTileEntity(x, y, z);
            ExternalConnectionContainer container = (ExternalConnectionContainer) player.openContainer;
            if (container.getTileEntity() != tile || container.getDirection()
                .ordinal() != side) return;
            if (!(tile instanceof IConduitBundle)) return;
            IConduitBundle bundle = (IConduitBundle) tile;
            MTEnderEssentiaConduit conduit = bundle.getConduit(MTEnderEssentiaConduit.class);
            if (conduit != null) {
                conduit.setConnectionMode(ForgeDirection.VALID_DIRECTIONS[side], ConnectionMode.VALUES[mode]);
                conduit.setPort(ForgeDirection.VALID_DIRECTIONS[side], settings);
                bundle.dirty();
            }
        });
    }
}
