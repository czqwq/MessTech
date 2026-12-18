package com.appliedbotania.channel;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.World;

import com.appliedbotania.BotaniaApplie;

import vazkii.botania.common.entity.EntitySpark;
import vazkii.botania.common.item.ModItems;

public final class EntityChannelSpark extends Entity {

    boolean bound;
    long placed;

    public EntityChannelSpark(World world) {
        super(world);
        setSize(.45F, .45F);
        noClip = true;
    }

    EntityChannelSpark(World world, double x, double y, double z, boolean main, boolean bound) {
        this(world);
        setPosition(x, y, z);
        dataWatcher.updateObject(16, (byte) (main ? 1 : 0));
        this.bound = bound;
        placed = world.getTotalWorldTime();
    }

    protected void entityInit() {
        dataWatcher.addObject(16, (byte) 0);
    }

    public boolean isMain() {
        return dataWatcher.getWatchableObjectByte(16) != 0;
    }

    public boolean canBeCollidedWith() {
        return !isDead;
    }

    int x() {
        return MathHelper.floor_double(posX);
    }

    int y() {
        return MathHelper.floor_double(posY);
    }

    int z() {
        return MathHelper.floor_double(posZ);
    }

    public ItemStack getPickedResult(MovingObjectPosition hit) {
        return new ItemStack(isMain() ? BotaniaApplie.mainSpark : BotaniaApplie.spark);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!worldObj.isRemote && !isDead) ChannelSparkNetwork.join(this);
    }

    @Override
    public void setDead() {
        if (!worldObj.isRemote) ChannelSparkNetwork.leave(this);
        super.setDead();
    }

    @Override
    public boolean interactFirst(EntityPlayer player) {
        ItemStack held = player.getHeldItem();
        if (isDead || held == null || held.getItem() != ModItems.twigWand) return false;
        if (player.isSneaking()) {
            if (!worldObj.isRemote && player.canPlayerEdit(x(), y(), z(), 1, held)) {
                if (!player.capabilities.isCreativeMode) entityDropItem(getPickedResult(null), 0);
                setDead();
            }
        } else if (worldObj.isRemote) {
            int radius = BotaniaApplie.radius;
            for (Object other : worldObj
                .getEntitiesWithinAABB(EntityChannelSpark.class, boundingBox.expand(radius, radius, radius))) {
                if (other instanceof EntityChannelSpark spark && spark != this && ChannelSparkNetwork.near(this, spark))
                    EntitySpark.particleBeam(this, spark);
            }
        } else if (bound) {
            player.addChatMessage(
                new ChatComponentTranslation("appliedbotania.spark.channels", ChannelSparkNetwork.channels(this)));
        } else {
            player.addChatMessage(new ChatComponentTranslation("appliedbotania.spark.relay"));
        }
        return true;
    }

    protected void readEntityFromNBT(NBTTagCompound tag) {
        dataWatcher.updateObject(16, tag.getByte("Main"));
        bound = tag.getBoolean("Bound");
        placed = tag.getLong("Placed");
    }

    protected void writeEntityToNBT(NBTTagCompound tag) {
        tag.setBoolean("Main", isMain());
        tag.setBoolean("Bound", bound);
        tag.setLong("Placed", placed);
    }
}
