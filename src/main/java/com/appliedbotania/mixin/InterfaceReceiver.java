package com.appliedbotania.mixin;

import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.appliedbotania.ae2.ManaNetworkAccess;
import com.appliedbotania.pool.InterfacePools;

import appeng.api.config.Actionable;
import appeng.tile.misc.TileInterface;
import appeng.tile.networking.TileCableBus;
import io.netty.buffer.ByteBuf;
import vazkii.botania.api.internal.IManaBurst;
import vazkii.botania.api.mana.IManaCollector;
import vazkii.botania.api.mana.IManaPool;
import vazkii.botania.api.mana.spark.ISparkAttachable;
import vazkii.botania.api.mana.spark.ISparkEntity;

@Mixin(value = { TileInterface.class, TileCableBus.class }, remap = false)
abstract class InterfaceReceiver implements IManaPool, IManaCollector, ISparkAttachable, InterfacePools.Target {

    @Unique
    private boolean appliedbotania$installed;

    public boolean appliedbotania$hasCard() {
        return appliedbotania$installed;
    }

    public void appliedbotania$setCard(boolean installed) {
        appliedbotania$installed = installed;
    }

    @Inject(method = { "writeToStream_TileInterface", "writeToStream_TileCableBus" }, at = @At("RETURN"), require = 1)
    private void appliedbotania$writeCard(ByteBuf data, CallbackInfo ci) {
        data.writeBoolean(InterfacePools.find((TileEntity) (Object) this) != null);
    }

    @Inject(method = { "readFromStream_TileInterface", "readFromStream_TileCableBus" }, at = @At("RETURN"), require = 1)
    private void appliedbotania$readCard(ByteBuf data, CallbackInfoReturnable<Boolean> cir) {
        appliedbotania$installed = data.readBoolean();
        TileEntity tile = (TileEntity) (Object) this;
        // A cable bus can swap to a TESR tile during readFromStream.
        if (tile.getWorldObj() != null && tile.getWorldObj()
            .getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) instanceof InterfacePools.Target current)
            current.appliedbotania$setCard(appliedbotania$installed);
    }

    @Unique
    private ManaNetworkAccess appliedbotania$network() {
        TileEntity tile = (TileEntity) (Object) this;
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote) return null;
        return ManaNetworkAccess.of(InterfacePools.find(tile));
    }

    public int getCurrentMana() {
        ManaNetworkAccess net = appliedbotania$network();
        if (net == null) return 0;
        long available = net.extract(Integer.MAX_VALUE, Actionable.SIMULATE);
        return ManaNetworkAccess.visible(available, net.insert(Integer.MAX_VALUE, Actionable.SIMULATE));
    }

    public int getMaxMana() {
        return (int) Math.min(Integer.MAX_VALUE, (long) getCurrentMana() + getAvailableSpaceForMana());
    }

    public int getAvailableSpaceForMana() {
        ManaNetworkAccess net = appliedbotania$network();
        return net == null ? 0 : (int) net.insert(Integer.MAX_VALUE, Actionable.SIMULATE);
    }

    public void recieveMana(int amount) {
        ManaNetworkAccess net = appliedbotania$network();
        if (net == null) return;
        if (amount > 0) net.insert(amount, Actionable.MODULATE);
        if (amount < 0) net.extract(-(long) amount, Actionable.MODULATE);
    }

    public boolean isFull() {
        return getAvailableSpaceForMana() == 0;
    }

    public boolean canRecieveManaFromBursts() {
        return appliedbotania$network() != null;
    }

    public boolean isOutputtingPower() {
        return canRecieveManaFromBursts();
    }

    public void onClientDisplayTick() {}

    public float getManaYieldMultiplier(IManaBurst burst) {
        return 1F;
    }

    public boolean canAttachSpark(ItemStack stack) {
        return !InterfacePools.rejected(this);
    }

    public void attachSpark(ISparkEntity spark) {}

    public boolean areIncomingTranfersDone() {
        return isFull();
    }

    public ISparkEntity getAttachedSpark() {
        TileEntity tile = (TileEntity) (Object) this;
        if (InterfacePools.rejected(tile)) return null;
        int x = tile.xCoord, y = tile.yCoord, z = tile.zCoord;
        List<?> sparks = tile.getWorldObj()
            .getEntitiesWithinAABB(ISparkEntity.class, AxisAlignedBB.getBoundingBox(x, y + 1, z, x + 1, y + 2, z + 1));
        return sparks.size() == 1 ? (ISparkEntity) sparks.get(0) : null;
    }
}
