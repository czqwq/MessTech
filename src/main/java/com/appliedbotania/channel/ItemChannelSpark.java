package com.appliedbotania.channel;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

public final class ItemChannelSpark extends Item {

    private final boolean main;

    public ItemChannelSpark(boolean main) {
        this.main = main;
    }

    @Override
    public boolean onItemUseFirst(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        return !world.isRemote && player.canPlayerEdit(x, y, z, side, stack)
            && place(stack, player, world, x + .5, y + 1.5, z + .5, true);
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        return world.isRemote || onItemUseFirst(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote || main) return stack;
        MovingObjectPosition hit = getMovingObjectPositionFromPlayer(world, player, false);
        if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK) return stack;
        Vec3 look = player.getLookVec();
        place(
            stack,
            player,
            world,
            player.posX + look.xCoord * 3,
            player.posY + player.getEyeHeight() + look.yCoord * 3,
            player.posZ + look.zCoord * 3,
            false);
        return stack;
    }

    private boolean place(ItemStack stack, EntityPlayer player, World world, double x, double y, double z,
        boolean bound) {
        int bx = MathHelper.floor_double(x), by = MathHelper.floor_double(y), bz = MathHelper.floor_double(z);
        if (!world.blockExists(bx, by, bz) || !player.canPlayerEdit(bx, by, bz, 1, stack)) return false;
        if (stack.stackSize <= 0 || bound && ChannelSparkNetwork.endpoint(world, bx, by - 1, bz, main) == null)
            return false;
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(bx, by, bz, bx + 1, by + 1, bz + 1);
        for (Object object : world.getEntitiesWithinAABB(EntityChannelSpark.class, box)) {
            EntityChannelSpark spark = (EntityChannelSpark) object;
            if (!spark.isDead && spark.x() == bx && spark.y() == by && spark.z() == bz) return false;
        }
        if (!world.spawnEntityInWorld(new EntityChannelSpark(world, x, y, z, main, bound))) return false;
        if (!player.capabilities.isCreativeMode) stack.stackSize--;
        return true;
    }
}
