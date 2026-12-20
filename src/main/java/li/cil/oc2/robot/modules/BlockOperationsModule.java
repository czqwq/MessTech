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
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent.Action;

import cpw.mods.fml.common.eventhandler.Event.Result;
import li.cil.oc2.block.DeviceTile;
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
        ForgeDirection dir = direction(side);
        if (!beginOperation()) return false;
        WorldServer world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        if (!world.blockExists(x, y, z) || world.isAirBlock(x, y, z)) return false;
        Block block = world.getBlock(x, y, z);
        if (block instanceof BlockCommandBlock || block.getMaterial()
            .isLiquid() || block.getBlockHardness(world, x, y, z) < 0) {
            return false;
        }
        int slot = robot.selectedSlot();
        IInventory inventory = cargo();
        ItemStack tool = inventory.getStackInSlot(slot);
        AxisAlignedBB bounds = AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1)
            .expand(0.5, 0.5, 0.5);
        Set<EntityItem> existing;
        RobotPlayer player = actor();
        try {
            if (tool != null) player.hold(inventory.decrStackSize(slot, tool.stackSize));
            if (!mayInteract(player, x, y, z, dir.getOpposite(), Action.LEFT_CLICK_BLOCK)
                || world.getBlock(x, y, z) != block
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
            player.returnItems(robot, slot);
        }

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
        return useOnBlock(side, true);
    }

    /** OC1 robot.use on a block. This deliberately does not emulate GUI, entity or long-press actions. */
    @RpcMethod(parameters = "side")
    public boolean use(String side) {
        return useOnBlock(side, false);
    }

    private boolean useOnBlock(String side, boolean placing) {
        ForgeDirection dir = direction(side);
        if (!beginOperation()) return false;
        WorldServer world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        if (!world.blockExists(x, y, z) || world.captureBlockSnapshots
            || world.restoringBlockSnapshots
            || !world.capturedBlockSnapshots.isEmpty()) return false;
        int slot = robot.selectedSlot();
        IInventory inventory = cargo();
        ItemStack held = inventory.getStackInSlot(slot);
        if (held == null || held.stackSize < 1) return false;

        boolean blockItem = held.getItem() instanceof ItemBlock;
        Block target = world.getBlock(x, y, z);
        if (target instanceof BlockCommandBlock) return false;
        if (blockItem) {
            // ItemBlock normally offsets the target when the clicked block is solid. Do not silently
            // redirect a placement back into the robot's cell or to a different protected coordinate.
            if (Block.getBlockFromItem(held.getItem()) instanceof BlockCommandBlock
                || !target.isReplaceable(world, x, y, z)) return false;
        } else if (placing || world.isAirBlock(x, y, z)) return false;

        ForgeDirection face = dir.getOpposite();
        float hitX = (face.offsetX + 1) * 0.5f;
        float hitY = (face.offsetY + 1) * 0.5f;
        float hitZ = (face.offsetZ + 1) * 0.5f;
        RobotPlayer player = actor();
        try {
            ItemStack item = inventory.decrStackSize(slot, blockItem ? 1 : held.stackSize);
            player.hold(item);
            if (!mayInteract(player, x, y, z, face, Action.RIGHT_CLICK_BLOCK) || world.getBlock(x, y, z) != target) {
                return false;
            }
            if (!placing && item.getItem()
                .onItemUseFirst(item, player, world, x, y, z, face.ordinal(), hitX, hitY, hitZ)) {
                return true;
            }
            if (item.stackSize <= 0 || player.getHeldItem() != item) return false;
            // Stack.tryPlaceItemIntoWorld posts Forge's single/multi-block PlaceEvent and restores
            // both block snapshots and item count when the event is cancelled.
            return item.tryPlaceItemIntoWorld(player, world, x, y, z, face.ordinal(), hitX, hitY, hitZ);
        } finally {
            try {
                // In 1.7.10 a throwing third-party Item.onItemUse can leave global capture enabled.
                if (world.captureBlockSnapshots) rollbackPlacement(world);
            } finally {
                player.returnItems(robot, slot);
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

    private boolean mayInteract(RobotPlayer player, int x, int y, int z, ForgeDirection face, Action action) {
        WorldServer world = server();
        if (!world.canMineBlock(player, x, y, z)
            || !player.canPlayerEdit(x, y, z, face.ordinal(), player.getHeldItem())) {
            return false;
        }
        if (world.getTileEntity(x, y, z) instanceof DeviceTile tile && !RobotEntity.canOperate(tile.owner(), player)) {
            return false;
        }
        PlayerInteractEvent event = ForgeEventFactory.onPlayerInteract(player, action, x, y, z, face.ordinal(), world);
        return !event.isCanceled() && event.useBlock != Result.DENY && event.useItem != Result.DENY;
    }

    @RpcMethod
    public int durability() {
        ItemStack tool = cargo().getStackInSlot(robot.selectedSlot());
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
