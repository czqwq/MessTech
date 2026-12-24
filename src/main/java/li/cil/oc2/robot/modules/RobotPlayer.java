/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.UUID;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import com.mojang.authlib.GameProfile;

import cpw.mods.fml.common.eventhandler.Event.Result;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.robot.RobotEntity;

/** A survival-mode Forge actor local to one robot. No player credentials or shared held-item state. */
public final class RobotPlayer extends FakePlayer {

    private RobotEntity active;

    RobotPlayer(WorldServer world) {
        super(world, new GameProfile(Config.fakePlayerUUID, "[oc2]"));
        // ForgeHooks.onBlockBreakEvent sends packets even for fake players and cancelled events.
        playerNetServerHandler = new NetHandlerPlayServer(mcServer, new NetworkManager(false), this) {

            @Override
            public void sendPacket(Packet packet) {}
        };
        theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
    }

    void prepare(RobotEntity robot) {
        if (active != null) throw new IllegalStateException("robot action already in progress");
        setPositionAndRotation(robot.posX, robot.posY, robot.posZ, robot.rotationYaw, robot.rotationPitch);
        rotationYawHead = rotationYaw;
        onGround = true;
        inventory.currentItem = 0;
        active = robot;
    }

    public UUID activeOwner() {
        return active == null || active.isDead || active.world() != worldObj ? null : active.owner();
    }

    boolean mayInteract(int x, int y, int z, ForgeDirection face, PlayerInteractEvent.Action action) {
        if (active == null || active.isDead
            || active.world() != worldObj
            || !worldObj.blockExists(x, y, z)
            || !worldObj.canMineBlock(this, x, y, z)
            || !canPlayerEdit(x, y, z, face.ordinal(), getHeldItem())) {
            return false;
        }
        Object tile = worldObj.getTileEntity(x, y, z);
        if (tile instanceof DeviceTile device && !RobotEntity.canOperate(device.owner(), this)) return false;
        PlayerInteractEvent event = ForgeEventFactory.onPlayerInteract(this, action, x, y, z, face.ordinal(), worldObj);
        return !event.isCanceled() && event.useBlock != Result.DENY
            && event.useItem != Result.DENY
            && active != null
            && !active.isDead
            && active.world() == worldObj
            && worldObj.blockExists(x, y, z)
            && worldObj.getTileEntity(x, y, z) == tile;
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates((int) Math.floor(posX), (int) Math.floor(posY), (int) Math.floor(posZ));
    }

    void hold(ItemStack stack) {
        inventory.mainInventory[0] = stack;
    }

    void aim(ForgeDirection direction, boolean sneaky) {
        rotationPitch = -90f * direction.offsetY;
        setSneaking(sneaky);
    }

    @Override
    public float getEyeHeight() {
        return active == null ? super.getEyeHeight() : active.height * 0.5f;
    }

    /** A damaged or transformed tool belongs in its own slot. Any extra drops are normal cargo. */
    void returnHeld(RobotEntity robot, int firstSlot, boolean equipped) {
        try {
            if (equipped) {
                IInventory equipment = robot.robotTool();
                ItemStack held = inventory.getStackInSlot(0);
                if (held != null && held.stackSize > 0
                    && equipment.getStackInSlot(0) == null
                    && equipment.isItemValidForSlot(0, held)
                    && held.stackSize <= Math.min(held.getMaxStackSize(), equipment.getInventoryStackLimit())
                    && Content.fitsPacket(held)) {
                    equipment.setInventorySlotContents(0, inventory.getStackInSlotOnClosing(0));
                }
            }
        } finally {
            returnItems(robot, firstSlot);
        }
    }

    /** Return the held item and anything a tool or a recipe inserted into the actor's inventory. */
    void returnItems(RobotEntity robot, int firstSlot) {
        finish(robot, firstSlot, true);
    }

    void finish(RobotEntity robot, int firstSlot, boolean keep) {
        active = null;
        setSneaking(false);
        clearItemInUse();
        // Container.onContainerClosed normally drops a carried stack into the world.
        ItemStack carried = inventory.getItemStack();
        inventory.setItemStack(null);
        try {
            if (openContainer != inventoryContainer) closeScreen();
        } finally {
            for (int i = 0; i < inventory.getSizeInventory(); i++) {
                ItemStack stack = inventory.getStackInSlotOnClosing(i);
                if (keep) returnItem(robot, firstSlot, stack);
            }
            if (keep) returnItem(robot, firstSlot, carried);
        }
    }

    private static void returnItem(RobotEntity robot, int firstSlot, ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return;
        ItemStack rest = Cargo.insert(robot.robotCargo(), stack, firstSlot);
        if (rest != null) robot.entityDropItem(rest, 0);
    }
}
