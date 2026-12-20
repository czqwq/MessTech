/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.Locale;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.robot.RobotEntity;

abstract class RobotModule {

    final RobotEntity robot;
    private final int slot;
    private final ItemStack module;
    private RobotPlayer player;

    RobotModule(RobotEntity robot, int slot) {
        this.robot = robot;
        this.slot = slot;
        module = robot.hardware()
            .getStackInSlot(slot);
    }

    final WorldServer server() {
        if (robot.isDead || !(robot.world() instanceof WorldServer world)
            || robot.hardware()
                .getStackInSlot(slot) != module) {
            throw new IllegalStateException("robot module is disconnected");
        }
        return world;
    }

    final IInventory cargo() {
        server();
        return robot.robotCargo();
    }

    final RobotPlayer actor() {
        WorldServer world = server();
        if (player == null || player.worldObj != world) player = new RobotPlayer(world);
        player.prepare(robot);
        return player;
    }

    /** Store only small persistent state on the removable module, independent of the current VM. */
    final NBTTagCompound data() {
        server();
        if (!module.hasTagCompound()) module.setTagCompound(new NBTTagCompound());
        NBTTagCompound root = module.getTagCompound();
        if (!root.hasKey("oc2Module", 10)) root.setTag("oc2Module", new NBTTagCompound());
        return root.getCompoundTag("oc2Module");
    }

    final ForgeDirection direction(String side) {
        server();
        return switch (side == null ? "front" : side.toLowerCase(Locale.ROOT)) {
            case "front", "f" -> robot.facing();
            case "up", "u" -> ForgeDirection.UP;
            case "down", "d" -> ForgeDirection.DOWN;
            default -> throw new IllegalArgumentException("expected front, up or down");
        };
    }

    static String side(int index) {
        return switch (index) {
            case 0 -> "front";
            case 1 -> "up";
            case 2 -> "down";
            default -> throw new IllegalArgumentException("invalid robot side");
        };
    }

    static int checkSlot(int index, int size) {
        if (index < 0 || index >= size) throw new IllegalArgumentException("slot out of range");
        return index;
    }

    static ItemStack copy(ItemStack stack) {
        return stack == null || stack.stackSize <= 0 ? null : stack.copy();
    }

    static boolean same(ItemStack a, ItemStack b) {
        return a != null && b != null && a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }
}
