package com.MessTech.common.ae2;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IIcon;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.me.GridAccessException;
import appeng.parts.p2p.IPartGT5Power;
import appeng.parts.p2p.PartP2PTunnelStatic;
import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.tileentity.IEnergyConnected;
import gregtech.api.util.GTUtility;
import ic2.api.energy.tile.IEnergySink;

/** A separately networked GT EU P2P part that preserves the incoming voltage exactly. */
public final class MTPartSuperconductorP2P extends PartP2PTunnelStatic<MTPartSuperconductorP2P>
    implements IPartGT5Power {

    private static final String CHAT = "chat.messtech.p2p.superconductor_gt_eu.";

    private TileEntity cachedTarget;
    private boolean cachedTargetValid;
    private boolean transferring;
    private int restRF;

    public MTPartSuperconductorP2P(ItemStack stack) {
        super(stack);
    }

    @Override
    public boolean onPartActivate(EntityPlayer player, Vec3 pos) {
        if (super.onPartActivate(player, pos)) return true;
        if (player.inventory.getCurrentItem() != null) return false;
        if (player.worldObj.isRemote) return true;

        MTPartSuperconductorP2P input = getInput();
        if (input == null) {
            player.addChatMessage(new ChatComponentTranslation(CHAT + "no_input"));
        } else {
            TileEntity tile = input.getTile();
            player.addChatMessage(
                new ChatComponentTranslation(
                    CHAT + (input == this ? "here" : "input"),
                    tile.getWorldObj().provider.dimensionId,
                    tile.xCoord,
                    tile.yCoord,
                    tile.zCoord));
        }
        String name = input == null ? getCustomName() : input.getCustomName();
        player.addChatMessage(new ChatComponentTranslation(CHAT + "name", name));
        player.addChatMessage(new ChatComponentTranslation(CHAT + "frequency", getFrequency()));
        return true;
    }

    @Override
    public void onTunnelNetworkChange() {
        super.onTunnelNetworkChange();
        cachedTargetValid = false;
    }

    @Override
    public void onNeighborChanged() {
        super.onNeighborChanged();
        cachedTargetValid = false;
    }

    @Nullable
    private TileEntity getTarget() {
        if (cachedTargetValid && (cachedTarget == null || !cachedTarget.isInvalid())) return cachedTarget;
        ForgeDirection side = getSide();
        TileEntity host = getTile();
        TileEntity target = host.getWorldObj()
            .getTileEntity(host.xCoord + side.offsetX, host.yCoord + side.offsetY, host.zCoord + side.offsetZ);
        // A neighbor update alone must not discard RF already paid for by the same receiver.
        if (target != cachedTarget) restRF = 0;
        cachedTargetValid = true;
        return cachedTarget = target;
    }

    @Override
    public long injectEnergyUnits(long voltage, long amperage) {
        // Adjacent tunnels can route power back into this input before the first injection returns.
        if (transferring || isOutput() || voltage <= 0 || amperage <= 0) return 0;
        long used = 0;
        transferring = true;
        try {
            for (MTPartSuperconductorP2P output : getOutputs()) {
                long remaining = amperage - used;
                long accepted = output.outputToTarget(voltage, remaining);
                if (accepted > 0) used += Math.min(accepted, remaining);
                if (used == amperage) break;
            }
        } catch (GridAccessException ignored) {
            // The grid can disconnect while a transfer is in progress.
        } finally {
            transferring = false;
        }
        return used;
    }

    private long outputToTarget(long voltage, long amperage) {
        if (!isOutput() || !getProxy().isActive() || amperage <= 0) return 0;
        TileEntity target = getTarget();
        if (target == null || target.isInvalid()) return 0;
        ForgeDirection side = getSide().getOpposite();
        if (target instanceof IEnergyConnected energyConnected) {
            return energyConnected.injectEnergyUnits(side, voltage, amperage);
        }
        if (target instanceof IEnergySink sink) {
            if (!sink.acceptsEnergyFrom(getTile(), side)) return 0;
            long used = 0;
            while (used < amperage && sink.getDemandedEnergy() > 0
                && sink.injectEnergy(side, voltage, voltage) < voltage) {
                used++;
            }
            return used;
        }
        if (GregTechAPI.mOutputRF && target instanceof IEnergyReceiver receiver) {
            return outputRF(target, receiver, side, voltage);
        }
        return 0;
    }

    private long outputRF(TileEntity target, IEnergyReceiver receiver, ForgeDirection side, long voltage) {
        int ratio = GregTechAPI.mEUtoRF;
        if (ratio <= 0) return 0;
        // Bound the multiplication before converting a long EU packet to the int RF API.
        long limit = (Integer.MAX_VALUE + 1L) * 100L;
        long packet = voltage > limit / ratio ? limit / 100L : voltage * ratio / 100L;
        if (GregTechAPI.mRFExplosions && GregTechAPI.sMachineExplosions
            && packet > 32L * ratio / 100
            && receiver.getMaxEnergyStored(side) < packet * 600L) {
            World world = target.getWorldObj();
            int x = target.xCoord, y = target.yCoord, z = target.zCoord;
            GTUtility.sendSoundToPlayers(world, SoundResource.IC2_MACHINES_MACHINE_OVERLOAD, 1F, -1F, x, y, z);
            world.setBlock(x, y, z, Blocks.air);
            float strength = Math.min(10F, GTValues.getExplosionPowerForVoltage(packet));
            world.createExplosion(null, x + 0.5, y + 0.5, z + 0.5, strength, true);
            return 0;
        }
        if (packet > Integer.MAX_VALUE) return 0;

        // AE2 offers at most one new amp per output, using up prepaid RF first.
        int offered = (int) Math.min(Integer.MAX_VALUE, packet + restRF);
        int received = Math.min(offered, receiver.receiveEnergy(side, offered, false));
        if (received <= 0) return 0;
        if (received <= restRF) {
            restRF -= received;
            return 0;
        }
        restRF = (int) (packet - (received - restRF));
        return 1;
    }

    @Override
    public boolean inputEnergy() {
        return !isOutput();
    }

    @Override
    public boolean outputsEnergy() {
        return isOutput();
    }

    @SideOnly(Side.CLIENT)
    @Override
    public IIcon getTypeTexture() {
        return Blocks.obsidian.getIcon(0, 0);
    }
}
