package com.MessTech.common.machine.AIC;

import static com.gtnewhorizon.gtnhlib.util.CoordinatePacker.pack;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import com.MessTech.common.block.MTBlocks;
import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 协议核心渲染方块的 TileEntity。服务端由 {@code MTAIC} 在结构成型/失效时写入
 * （active + 环等级 + 舰轴旋转），再通过 S35 同步给客户端 TESR。
 * <p>
 * 成型前 active=false：TESR 什么也不画，玩家看到的是实体静态环；
 * 成型后 active=true、实体环被清空：TESR 绘制等离子核心球 + 对应等级的旋转绕组环。
 */
public class TileEntityAICCore extends TileEntity {

    private boolean rendererActive;
    /** 已解锁的环等级：1..3；0 表示尚未成型。 */
    private int ringTier;
    private ExtendedFacing facing = ExtendedFacing.SOUTH_NORMAL_NONE;
    private boolean ringRotationEnabled = true;
    private long ringAnimationTicks;
    private long ringAnimationEpoch;
    private boolean hasController;
    private int controllerX, controllerY, controllerZ;

    boolean belongsTo(IGregTechTileEntity owner) {
        return hasController && owner != null
            && owner.getWorld() == worldObj
            && controllerX == owner.getXCoord()
            && controllerY == owner.getYCoord()
            && controllerZ == owner.getZCoord();
    }

    boolean canBind(IGregTechTileEntity owner) {
        return !hasController || belongsTo(owner);
    }

    boolean bind(IGregTechTileEntity owner) {
        if (!canBind(owner)) return false;
        // A newly formed controller at the same coordinates supersedes any queued removal.
        AICCoreRemovals.get(worldObj)
            .consume(pack(xCoord, yCoord, zCoord), pack(owner.getXCoord(), owner.getYCoord(), owner.getZCoord()));
        if (hasController) return true;
        hasController = true;
        controllerX = owner.getXCoord();
        controllerY = owner.getYCoord();
        controllerZ = owner.getZCoord();
        markDirty();
        return true;
    }

    void removeAnchor() {
        if (worldObj.getBlock(xCoord, yCoord, zCoord) == MTBlocks.aicCore
            && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this) {
            worldObj.setBlockToAir(xCoord, yCoord, zCoord);
        }
    }

    @Override
    public void updateEntity() {
        if (worldObj.isRemote || !hasController || worldObj.getTotalWorldTime() % 20 != 0) return;
        if (AICCoreRemovals.get(worldObj)
            .consume(pack(xCoord, yCoord, zCoord), pack(controllerX, controllerY, controllerZ))) {
            removeAnchor();
            return;
        }
        if (!worldObj.blockExists(controllerX, controllerY, controllerZ)) return;
        final TileEntity tile = worldObj.getTileEntity(controllerX, controllerY, controllerZ);
        if (!(tile instanceof IGregTechTileEntity base) || !(base.getMetaTileEntity() instanceof MTAIC aic)
            || !aic.ownsRenderer(xCoord, yCoord, zCoord)) {
            removeAnchor();
        }
    }

    private long currentTick() {
        return worldObj == null ? ringAnimationEpoch : worldObj.getTotalWorldTime();
    }

    private long elapsedRingTicks() {
        return ringAnimationTicks + (ringRotationEnabled ? Math.max(0, currentTick() - ringAnimationEpoch) : 0);
    }

    public float getRingAnimationTime(float partialTicks) {
        // All three angular speeds repeat after 3600 ticks; keep float precision in old worlds.
        return (elapsedRingTicks() % 3600) + (ringRotationEnabled ? partialTicks : 0);
    }

    public boolean isRendererActive() {
        return rendererActive;
    }

    public int getRingTier() {
        return ringTier;
    }

    public ExtendedFacing getFacing() {
        return facing;
    }

    /** 服务端调用：写入渲染状态并同步到客户端。 */
    void setRendererState(int tier, ExtendedFacing orientation, boolean rotating) {
        if (rendererActive && ringTier == tier && facing == orientation && ringRotationEnabled == rotating) return;
        ringAnimationTicks = elapsedRingTicks();
        ringAnimationEpoch = currentTick();
        ringRotationEnabled = rotating;
        rendererActive = true;
        ringTier = Math.max(0, Math.min(3, tier));
        facing = orientation;
        markDirty();
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    @Override
    public boolean canUpdate() {
        return true;
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return 512.0D * 512.0D;
    }

    @Override
    public boolean shouldRenderInPass(int pass) {
        return pass == 0;
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return AxisAlignedBB
            .getBoundingBox(xCoord - 28, yCoord - 28, zCoord - 28, xCoord + 28, yCoord + 28, zCoord + 28);
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);
        nbt.setBoolean("AICActive", rendererActive);
        nbt.setByte("AICTier", (byte) ringTier);
        nbt.setInteger("AICFacing", facing.getIndex());
        nbt.setBoolean("AICRingRotation", ringRotationEnabled);
        nbt.setLong("AICRingAnimationTicks", elapsedRingTicks());
        nbt.setLong("AICRingAnimationEpoch", currentTick());
        nbt.setBoolean("AICHasController", hasController);
        nbt.setInteger("AICControllerX", controllerX);
        nbt.setInteger("AICControllerY", controllerY);
        nbt.setInteger("AICControllerZ", controllerZ);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);
        rendererActive = nbt.getBoolean("AICActive");
        ringTier = Math.max(0, Math.min(3, nbt.getByte("AICTier")));
        facing = nbt.hasKey("AICFacing") ? ExtendedFacing.byIndex(nbt.getInteger("AICFacing"))
            : switch (nbt.getByte("AICRotation") & 3) {
            case 1 -> ExtendedFacing.EAST_NORMAL_NONE;
            case 2 -> ExtendedFacing.NORTH_NORMAL_NONE;
            case 3 -> ExtendedFacing.WEST_NORMAL_NONE;
            default -> ExtendedFacing.SOUTH_NORMAL_NONE;
            };
        ringRotationEnabled = !nbt.hasKey("AICRingRotation") || nbt.getBoolean("AICRingRotation");
        ringAnimationTicks = nbt.getLong("AICRingAnimationTicks");
        ringAnimationEpoch = nbt.getLong("AICRingAnimationEpoch");
        hasController = nbt.getBoolean("AICHasController");
        controllerX = nbt.getInteger("AICControllerX");
        controllerY = nbt.getInteger("AICControllerY");
        controllerZ = nbt.getInteger("AICControllerZ");
    }

    @Override
    public Packet getDescriptionPacket() {
        final NBTTagCompound tag = new NBTTagCompound();
        writeToNBT(tag);
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void onDataPacket(NetworkManager net, S35PacketUpdateTileEntity packet) {
        readFromNBT(packet.func_148857_g());
    }
}
