/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.util.FakePlayer;

import com.mojang.authlib.GameProfile;

import li.cil.oc2.Config;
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

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates((int) Math.floor(posX), (int) Math.floor(posY), (int) Math.floor(posZ));
    }

    void hold(ItemStack stack) {
        inventory.mainInventory[0] = stack;
    }

    /** Return the held item and anything a tool or a recipe inserted into the actor's inventory. */
    void returnItems(RobotEntity robot, int firstSlot) {
        finish(robot, firstSlot, true);
    }

    void finish(RobotEntity robot, int firstSlot, boolean keep) {
        active = null;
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
