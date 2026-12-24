/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidBlock;

import cpw.mods.fml.common.Loader;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOEventSource;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcMethod;

/** Built-in robot device. All world reads and actions are dispatched on the server thread. */
@IODeviceDescription(name = "ROBOT")
public final class RobotDevice implements IOEventSource {

    private static final String[] SIDES = { "front", "up", "down" };
    private static final String[] MOVEMENTS = { "forward", "backward", "upward", "downward" };
    private static final String[] ROTATIONS = { "left", "right" };
    private final RobotEntity robot;
    private final RobotMotion motion;
    private final RpcDevice device;
    private final Set<IOBusContext> contexts = new HashSet<>();

    RobotDevice(RobotEntity robot, RobotMotion motion) {
        this.robot = robot;
        this.motion = motion;
        device = new RpcDevice(robot.machineId() + ":robot", "robot", this);
    }

    RpcDevice rpc() {
        return device;
    }

    @Override
    public void mountIO(IOBusContext context) {
        contexts.add(context);
    }

    @Override
    public void unmountIO(IOBusContext context) {
        contexts.remove(context);
    }

    void completed(int actionId, RobotMotion.Result result) {
        device.sendEvent("robotActionCompleted", Map.of("actionId", actionId, "result", result.name()));
        for (IOBusContext context : contexts) context.sendEvent(1, actionId & 0xFFFF);
    }

    @RpcMethod
    public String getFacing() {
        return robot.facing()
            .name()
            .toLowerCase(Locale.ROOT);
    }

    @RpcMethod
    public Map<String, Integer> getPosition() {
        int[] p = robot.position();
        return Map.of("x", p[0], "y", p[1], "z", p[2]);
    }

    @RpcMethod
    @IOCallback(19)
    public void calibratePosition() {
        robot.calibrate();
    }

    @RpcMethod
    public int getEnergyStored() {
        return robot.energy();
    }

    @RpcMethod
    public int getEnergyCapacity() {
        return robot.energyCapacity();
    }

    @RpcMethod
    public int getSelectedSlot() {
        return robot.selectedSlot();
    }

    @RpcMethod(parameters = "slot")
    public int setSelectedSlot(int slot) {
        robot.setSelectedSlot(slot);
        return getSelectedSlot();
    }

    @RpcMethod(parameters = "slot")
    public Map<String, Object> getStackInSlot(int slot) {
        return WorldDevices.item(stack(slot));
    }

    @RpcMethod
    public Map<String, Object> getEquippedTool() {
        return WorldDevices.item(
            robot.robotTool()
                .getStackInSlot(0));
    }

    @RpcMethod
    public Map<String, Object> getToolDurability() {
        return ToolDurability.read(
            robot.robotTool()
                .getStackInSlot(0),
            stack(getSelectedSlot()),
            Loader::isModLoaded);
    }

    @RpcMethod
    public Map<String, Object> getFluid() {
        return WorldDevices.fluid(
            robot.tank()
                .getFluid());
    }

    @RpcMethod(parameters = "side")
    public String detect(String side) {
        ForgeDirection direction = direction(side);
        World world = robot.worldObj;
        int x = robot.x() + direction.offsetX;
        int y = robot.y() + direction.offsetY;
        int z = robot.z() + direction.offsetZ;
        if (!world.blockExists(x, y, z) || y >= world.getHeight()) return "solid";
        Block block = world.getBlock(x, y, z);
        List<AxisAlignedBB> collisions = new ArrayList<>();
        block.addCollisionBoxesToList(
            world,
            x,
            y,
            z,
            AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1),
            collisions,
            robot);
        if (!collisions.isEmpty()) return "solid";
        return block.getMaterial()
            .isLiquid() || block instanceof IFluidBlock ? "fluid" : "air";
    }

    private ForgeDirection direction(String side) {
        if (side == null) throw new IllegalArgumentException("missing side");
        return switch (side.toLowerCase(Locale.ROOT)) {
            case "f", "front" -> robot.facing();
            case "u", "up" -> ForgeDirection.UP;
            case "d", "down" -> ForgeDirection.DOWN;
            default -> throw new IllegalArgumentException("expected front, up or down");
        };
    }

    /** OC1 WorldAware has a richer obstacle vocabulary than the three values in OC2's binary protocol. */
    @RpcMethod(parameters = "side")
    public Map<String, Object> detectBlock(String side) {
        ForgeDirection direction = direction(side);
        World world = robot.worldObj;
        int x = robot.x() + direction.offsetX;
        int y = robot.y() + direction.offsetY;
        int z = robot.z() + direction.offsetZ;
        if (!world.blockExists(x, y, z) || y >= world.getHeight()) return obstacle(true, "solid");
        AxisAlignedBB bounds = AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1);
        for (Entity entity : world.getEntitiesWithinAABBExcludingEntity(robot, bounds)) {
            if (!entity.isDead && (entity instanceof EntityLivingBase || entity instanceof EntityMinecart
                || entity instanceof RobotEntity)) return obstacle(true, "entity");
        }
        Block block = world.getBlock(x, y, z);
        if (block.isAir(world, x, y, z)) return obstacle(false, "air");
        boolean liquid = block.getMaterial()
            .isLiquid() || block instanceof IFluidBlock;
        if (liquid || block.isReplaceable(world, x, y, z)) {
            return obstacle(
                !WorldDevices.canAccess(robot, x, y, z, direction.getOpposite()),
                liquid ? "liquid" : "replaceable");
        }
        return obstacle(true, block.getCollisionBoundingBoxFromPool(world, x, y, z) == null ? "passable" : "solid");
    }

    private static Map<String, Object> obstacle(boolean blocked, String kind) {
        return Map.of("blocked", blocked, "kind", kind);
    }

    /** Compare the registered block and its placement metadata. A scanner is not required by OC1. */
    @RpcMethod(parameters = { "side", "fuzzy" })
    public boolean compareBlock(String side, boolean fuzzy) {
        ForgeDirection direction = direction(side);
        ItemStack selected = stack(getSelectedSlot());
        if (selected == null || !(selected.getItem() instanceof ItemBlock item)) return false;
        World world = robot.worldObj;
        int x = robot.x() + direction.offsetX;
        int y = robot.y() + direction.offsetY;
        int z = robot.z() + direction.offsetZ;
        return world.blockExists(x, y, z) && y < world.getHeight()
            && Block.getBlockFromItem(item) == world.getBlock(x, y, z)
            && (fuzzy || !item.getHasSubtypes()
                || item.getMetadata(selected.getItemDamage()) == world.getBlockMetadata(x, y, z));
    }

    @RpcMethod(parameters = "direction")
    public boolean move(String direction) {
        return queueMove(direction) > 0;
    }

    @RpcMethod(parameters = "direction")
    public boolean turn(String direction) {
        return queueTurn(direction) > 0;
    }

    // OC1 scripts can run concurrently. Return the ID atomically so another process cannot claim the last ID.
    @RpcMethod(parameters = "direction")
    public int queueMove(String direction) {
        return enqueue(RobotMotion.Action.move(direction));
    }

    @RpcMethod(parameters = "direction")
    public int queueTurn(String direction) {
        return enqueue(RobotMotion.Action.turn(direction));
    }

    private int enqueue(RobotMotion.Action action) {
        if (robot.isDead || !robot.machine()
            .isRunning()) return -1;
        int id = motion.enqueue(action);
        if (id > 0) robot.changed();
        return id;
    }

    @RpcMethod
    public int getLastActionId() {
        return motion.lastId();
    }

    @RpcMethod
    public int getQueuedActionCount() {
        return motion.count();
    }

    @RpcMethod(parameters = "actionId")
    public String getActionResult(int actionId) {
        RobotMotion.Result result = motion.result(actionId, false);
        return result == null ? null : result.name();
    }

    @RpcMethod
    public int getStatusColor() {
        return robot.getStatusColor();
    }

    @RpcMethod(parameters = "color")
    public int setStatusColor(int color) {
        robot.setStatusColor(color);
        return getStatusColor();
    }

    @RpcMethod
    public double getStatusValue() {
        return robot.getStatusValue();
    }

    @RpcMethod(parameters = "value")
    public double setStatusValue(double value) {
        robot.setStatusValue((float) value);
        return getStatusValue();
    }

    @RpcMethod
    public String getName() {
        return robot.robotName();
    }

    @RpcMethod
    public int getInventorySize() {
        return robot.robotCargo()
            .getSizeInventory();
    }

    @RpcMethod
    public int getTankCapacity() {
        return robot.tank()
            .getCapacity();
    }

    private ItemStack stack(int slot) {
        if (slot < 0 || slot >= getInventorySize()) throw new IllegalArgumentException("invalid inventory slot");
        return robot.robotCargo()
            .getStackInSlot(slot);
    }

    /** OC1 InventoryControl and InventoryAnalytics semantics, with OC2's zero-based slots. */
    @RpcMethod(parameters = { "otherSlot", "checkNBT" })
    public boolean compareTo(int otherSlot, boolean checkNBT) {
        return WorldDevices.compareStacks(stack(getSelectedSlot()), stack(otherSlot), checkNBT);
    }

    @RpcMethod(parameters = "otherSlot")
    public boolean isEquivalentTo(int otherSlot) {
        return WorldDevices.areStacksEquivalent(stack(getSelectedSlot()), stack(otherSlot));
    }

    @RpcMethod(parameters = { "otherSlot", "count" })
    public boolean transferTo(int otherSlot, int count) {
        return RobotInventory.transfer(robot.robotCargo(), getSelectedSlot(), otherSlot, count);
    }

    private static String option(String[] values, int index) {
        if (index < 0 || index >= values.length) throw new IllegalArgumentException("invalid direction");
        return values[index];
    }

    @IOCallback(1)
    public void detect(IOInputStream input, IOOutputStream output) throws IOException {
        output.writeU8(switch (detect(option(SIDES, input.readU8()))) {
            case "air" -> 0;
            case "fluid" -> 1;
            default -> 2;
        });
    }

    @IOCallback(2)
    public void getEnergyStored(IOOutputStream output) throws IOException {
        output.writeU32(getEnergyStored());
    }

    @IOCallback(3)
    public void getEnergyCapacity(IOOutputStream output) throws IOException {
        output.writeU32(getEnergyCapacity());
    }

    @IOCallback(4)
    public void getSelectedSlot(IOOutputStream output) throws IOException {
        output.writeU8(getSelectedSlot());
    }

    @IOCallback(5)
    public void setSelectedSlot(IOInputStream input, IOOutputStream output) throws IOException {
        output.writeU8(setSelectedSlot(input.readU8()));
    }

    @IOCallback(6)
    public void getStackInSlot(IOInputStream input, IOOutputStream output) throws IOException {
        WorldDevices.writeItem(stack(input.readU8()), output);
    }

    @IOCallback(7)
    public void move(IOInputStream input, IOOutputStream output) throws IOException {
        output.writeU8(move(option(MOVEMENTS, input.readU8())) ? 1 : 0);
    }

    @IOCallback(8)
    public void turn(IOInputStream input, IOOutputStream output) throws IOException {
        output.writeU8(turn(option(ROTATIONS, input.readU8())) ? 1 : 0);
    }

    @IOCallback(9)
    public void getLastActionId(IOOutputStream output) throws IOException {
        output.writeU16(getLastActionId());
    }

    @IOCallback(10)
    public void getQueuedActionCount(IOOutputStream output) throws IOException {
        output.writeU8(getQueuedActionCount());
    }

    @IOCallback(11)
    public void getActionResult(IOInputStream input, IOOutputStream output) throws IOException {
        RobotMotion.Result result = motion.result(input.readU16(), true);
        output.writeU8(result == null ? 0 : result.ordinal() + 1);
    }

    @IOCallback(12)
    public void getStatusColor(IOOutputStream output) throws IOException {
        int color = getStatusColor();
        output.writeU8(color >>> 16);
        output.writeU8(color >>> 8);
        output.writeU8(color);
    }

    @IOCallback(13)
    public void setStatusColor(IOInputStream input) throws IOException {
        setStatusColor((input.readU8() << 16) | (input.readU8() << 8) | input.readU8());
    }

    @IOCallback(14)
    public void getStatusValue(IOOutputStream output) throws IOException {
        output.writeU8((int) Math.round(getStatusValue() * 255));
    }

    @IOCallback(15)
    public void setStatusValue(IOInputStream input) throws IOException {
        setStatusValue(input.readU8() / 255.0);
    }

    @IOCallback(16)
    public void getFluid(IOOutputStream output) throws IOException {
        WorldDevices.writeFluid(
            robot.tank()
                .getFluid(),
            output);
    }

    @IOCallback(17)
    public void getFacing(IOOutputStream output) throws IOException {
        output.writeU8(switch (robot.facing()) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> throw new IllegalStateException("robot does not face horizontally");
        });
    }

    @IOCallback(18)
    public void getPosition(IOOutputStream output) throws IOException {
        for (int axis : robot.position()) output.writeU16(axis);
    }
}
