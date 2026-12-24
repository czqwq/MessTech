/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCommandBlock;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent.Action;

import cpw.mods.fml.common.eventhandler.Event.Result;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "BLKOPS")
public final class BlockOperationsModule extends RobotModule {

    private static final int MIN_COOLDOWN = 20;
    private static final int MAX_COOLDOWN = 15 * 20;

    BlockOperationsModule(RobotEntity robot, int slot) {
        super(robot, slot);
    }

    @RpcMethod(energy = 1)
    public boolean excavate() {
        return excavate("front");
    }

    @RpcMethod(energy = 1, parameters = "side")
    public boolean excavate(String side) {
        return excavateOn(side, -1, false);
    }

    @RpcMethod(energy = 1, parameters = { "side", "face", "sneaky" })
    public boolean excavateOn(String side, int face, boolean sneaky) {
        ForgeDirection dir = direction(side);
        ForgeDirection clicked = clickedFace(robot.facing(), dir, face, false);
        if (!beginOperation()) return false;
        WorldServer world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        if (!world.blockExists(x, y, z) || world.isAirBlock(x, y, z)
            || world.captureBlockSnapshots
            || world.restoringBlockSnapshots
            || !world.capturedBlockSnapshots.isEmpty()) return false;
        Block block = world.getBlock(x, y, z);
        if (block instanceof BlockCommandBlock || block.getMaterial()
            .isLiquid() || block.getBlockHardness(world, x, y, z) < 0) {
            return false;
        }
        int slot = robot.selectedSlot();
        IInventory inventory = cargo();
        boolean equipped = robot.robotTool()
            .getStackInSlot(0) != null;
        IInventory tools = equipped ? robot.robotTool() : inventory;
        int toolSlot = equipped ? 0 : slot;
        ItemStack tool = tools.getStackInSlot(toolSlot);
        AxisAlignedBB bounds = AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1)
            .expand(0.5, 0.5, 0.5);
        Set<EntityItem> existing;
        RobotPlayer player = actor();
        try {
            player.aim(dir, sneaky);
            if (tool != null) player.hold(tools.decrStackSize(toolSlot, tool.stackSize));
            if (!player.mayInteract(x, y, z, clicked, Action.LEFT_CLICK_BLOCK) || world.getBlock(x, y, z) != block
                || !block.canHarvestBlock(player, world.getBlockMetadata(x, y, z))) {
                return false;
            }
            float progress = block.getPlayerRelativeBlockHardness(player, world, x, y, z);
            if (!(progress > 0)) return false;
            int ticks = (int) Math.ceil(1d / progress);
            if (ticks > MAX_COOLDOWN) return false;
            existing = new HashSet<>(world.getEntitiesWithinAABB(EntityItem.class, bounds));

            // The Forge path posts BreakEvent, invokes tool callbacks, applies wear, handles silk touch,
            // fortune and modded tile drops, and honors removedByPlayer returning false.
            if (!player.theItemInWorldManager.tryHarvestBlock(x, y, z)) return false;
            cooldown(Math.max(MIN_COOLDOWN, ticks));
        } finally {
            player.returnHeld(robot, slot, equipped);
        }

        player.prepare(robot);
        try {
            for (EntityItem item : world.getEntitiesWithinAABB(EntityItem.class, bounds)) {
                if (existing.contains(item) || item.isDead || item.func_145798_i() != null) continue;
                EntityItemPickupEvent event = new EntityItemPickupEvent(player, item);
                if (MinecraftForge.EVENT_BUS.post(event) || event.getResult() != Result.DEFAULT || item.isDead)
                    continue;
                ItemStack stack = item.getEntityItem();
                if (stack.stackSize <= 0) continue;
                ItemStack rest = Cargo.insert(inventory, stack, slot + 1);
                if (rest == null) item.setDead();
                else if (rest.stackSize != stack.stackSize) item.setEntityItemStack(rest);
            }
        } finally {
            player.returnItems(robot, slot + 1);
        }
        return true;
    }

    @RpcMethod
    public boolean place() {
        return place("front");
    }

    @RpcMethod(parameters = "side")
    public boolean place(String side) {
        return placeOn(side, -1, false);
    }

    @RpcMethod(parameters = { "side", "face", "sneaky" })
    public boolean placeOn(String side, int face, boolean sneaky) {
        return useOnBlock(side, face, sneaky, true);
    }

    @RpcMethod(parameters = "side")
    public boolean use(String side) {
        return useOn(side, -1, false);
    }

    @RpcMethod(parameters = { "side", "face", "sneaky" })
    public boolean useOn(String side, int face, boolean sneaky) {
        return useOnBlock(side, face, sneaky, false);
    }

    /** OC1 has local side 4 on the robot's right. Use clicks a face, swing/place aim towards a face. */
    static ForgeDirection clickedFace(ForgeDirection facing, ForgeDirection target, int index, boolean use) {
        if (index == -1) return use ? target : target.getOpposite();
        ForgeDirection local = switch (index) {
            case 0 -> ForgeDirection.DOWN;
            case 1 -> ForgeDirection.UP;
            case 2 -> facing.getOpposite();
            case 3 -> facing;
            case 4 -> facing.getRotation(ForgeDirection.UP);
            case 5 -> facing.getRotation(ForgeDirection.DOWN);
            default -> throw new IllegalArgumentException("invalid side");
        };
        if (use) return local;
        if (local == target.getOpposite()) throw new IllegalArgumentException("unsupported side");
        return local.getOpposite();
    }

    private boolean useOnBlock(String side, int index, boolean sneaky, boolean placing) {
        ForgeDirection dir = direction(side);
        ForgeDirection face = clickedFace(robot.facing(), dir, index, !placing);
        if (!beginOperation()) return false;
        WorldServer world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        if (!world.blockExists(x, y, z) || world.captureBlockSnapshots
            || world.restoringBlockSnapshots
            || !world.capturedBlockSnapshots.isEmpty()) return false;
        int slot = robot.selectedSlot();
        boolean equipped = !placing && robot.robotTool()
            .getStackInSlot(0) != null;
        IInventory inventory = equipped ? robot.robotTool() : cargo();
        int toolSlot = equipped ? 0 : slot;
        ItemStack held = inventory.getStackInSlot(toolSlot);
        if (held != null && held.stackSize < 1) return false;

        boolean blockItem = held != null && held.getItem() instanceof ItemBlock;
        Block target = world.getBlock(x, y, z);
        if (target instanceof BlockCommandBlock) return false;
        if (blockItem) {
            // ItemBlock normally offsets the target when the clicked block is solid. Do not silently
            // redirect a placement back into the robot's cell or to a different protected coordinate.
            if (Block.getBlockFromItem(held.getItem()) instanceof BlockCommandBlock
                || placing && !target.isReplaceable(world, x, y, z)) return false;
        } else if (placing || world.isAirBlock(x, y, z)) return false;

        float hitX = (face.offsetX + 1) * 0.5f;
        float hitY = (face.offsetY + 1) * 0.5f;
        float hitZ = (face.offsetZ + 1) * 0.5f;
        RobotPlayer player = actor();
        try {
            player.aim(dir, sneaky);
            ItemStack item = held == null ? null : inventory.decrStackSize(toolSlot, placing ? 1 : held.stackSize);
            player.hold(item);
            if (!player.mayInteract(x, y, z, face, Action.RIGHT_CLICK_BLOCK) || world.getBlock(x, y, z) != target) {
                return false;
            }
            if (!placing && item != null
                && item.getItem()
                    .onItemUseFirst(item, player, world, x, y, z, face.ordinal(), hitX, hitY, hitZ)) {
                if (item.stackSize <= 0) ForgeEventFactory.onPlayerDestroyItem(player, item);
                return true;
            }
            if (world.getBlock(x, y, z) != target || player.getHeldItem() != item) return false;
            if (!placing && !world.isAirBlock(x, y, z)
                && (!sneaky || item == null
                    || item.getItem()
                        .doesSneakBypassUse(world, x, y, z, player))
                && target.onBlockActivated(world, x, y, z, player, face.ordinal(), hitX, hitY, hitZ)) return true;
            if (item == null || item.stackSize <= 0
                || player.getHeldItem() != item
                || world.getBlock(x, y, z) != target
                || blockItem && !target.isReplaceable(world, x, y, z)) return false;
            // Stack.tryPlaceItemIntoWorld posts Forge's single/multi-block PlaceEvent and restores
            // both block snapshots and item count when the event is cancelled.
            return item.tryPlaceItemIntoWorld(player, world, x, y, z, face.ordinal(), hitX, hitY, hitZ);
        } finally {
            try {
                // In 1.7.10 a throwing third-party Item.onItemUse can leave global capture enabled.
                if (world.captureBlockSnapshots) rollbackPlacement(world);
            } finally {
                player.returnHeld(robot, slot, equipped);
            }
        }
    }

    private static void rollbackPlacement(WorldServer world) {
        world.captureBlockSnapshots = false;
        world.restoringBlockSnapshots = true;
        try {
            for (int i = world.capturedBlockSnapshots.size() - 1; i >= 0; i--) {
                world.capturedBlockSnapshots.get(i)
                    .restore(true, false);
            }
        } finally {
            world.capturedBlockSnapshots.clear();
            world.restoringBlockSnapshots = false;
        }
    }

    @RpcMethod
    public int durability() {
        IInventory inventory = cargo();
        ItemStack tool = robot.robotTool()
            .getStackInSlot(0);
        if (tool == null) tool = inventory.getStackInSlot(robot.selectedSlot());
        if (tool == null || !tool.isItemStackDamageable()) return 0;
        return Math.max(0, tool.getMaxDamage() - tool.getItemDamage());
    }

    private boolean beginOperation() {
        NBTTagCompound state = data();
        long elapsed = server().getTotalWorldTime() - state.getLong("cooldown");
        int delay = Math.min(MAX_COOLDOWN, Math.max(MIN_COOLDOWN, state.getInteger("cooldown_ticks")));
        if (state.hasKey("cooldown") && elapsed >= 0 && elapsed < delay) return false;
        cooldown(MIN_COOLDOWN);
        return true;
    }

    private void cooldown(int ticks) {
        NBTTagCompound state = data();
        state.setLong("cooldown", server().getTotalWorldTime());
        state.setInteger("cooldown_ticks", ticks);
        robot.changed();
    }

    @IOCallback(value = 1, energy = 1)
    public void excavate(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(excavate(side(args.readU8())) ? 1 : 0);
    }

    @IOCallback(2)
    public void place(IOInputStream args, IOOutputStream out) throws IOException {
        out.writeU8(place(side(args.readU8())) ? 1 : 0);
    }

    @IOCallback(3)
    public void durability(IOOutputStream out) throws IOException {
        out.writeU32(durability());
    }
}
