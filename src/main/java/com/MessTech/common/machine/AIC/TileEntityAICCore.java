package com.MessTech.common.machine.AIC;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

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
    /** 舰轴（本地 X 轴）在世界的旋转：0=+X, 1=-Z, 2=-X, 3=+Z。 */
    private int axisRotation;
    private boolean ringRotationEnabled = true;
    private long ringAnimationTicks;
    private long ringAnimationEpoch;
    private boolean hasController;
    private int controllerX, controllerY, controllerZ;

    public void setController(int x, int y, int z) {
        if (hasController && controllerX == x && controllerY == y && controllerZ == z) return;
        hasController = true;
        controllerX = x;
        controllerY = y;
        controllerZ = z;
        markDirty();
    }

    @Override
    public void updateEntity() {
        if (worldObj.isRemote || !rendererActive || !hasController || worldObj.getTotalWorldTime() % 20 != 0) return;
        if (!worldObj.blockExists(controllerX, controllerY, controllerZ)) return;
        final TileEntity tile = worldObj.getTileEntity(controllerX, controllerY, controllerZ);
        if (!(tile instanceof IGregTechTileEntity base) || !(base.getMetaTileEntity() instanceof MTAIC aic)
            || !aic.ownsRenderer(xCoord, yCoord, zCoord)) {
            setRendererState(false, 0, axisRotation, ringRotationEnabled);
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

    public int getAxisRotation() {
        return axisRotation;
    }

    /** 服务端调用：写入渲染状态并同步到客户端。 */
    public void setRendererState(boolean active, int tier, int rotation, boolean rotating) {
        if (rendererActive == active && ringTier == tier && axisRotation == rotation && ringRotationEnabled == rotating)
            return;
        ringAnimationTicks = elapsedRingTicks();
        ringAnimationEpoch = currentTick();
        ringRotationEnabled = rotating;
        rendererActive = active;
        ringTier = Math.max(0, Math.min(3, tier));
        axisRotation = rotation & 3;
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
        nbt.setByte("AICRotation", (byte) axisRotation);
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
        axisRotation = nbt.getByte("AICRotation") & 3;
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
