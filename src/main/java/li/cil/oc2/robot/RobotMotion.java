/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraftforge.common.util.ForgeDirection;

/** Commands resolve relative directions when they reach the head of the queue, not when issued. */
final class RobotMotion {

    private static final int CAPACITY = 16;
    private static final double STEP = 1.0 / 20;
    private static final float ROTATION_STEP = 90f / 20;
    private static final double EPSILON = 0.000001;
    private final Deque<Command> queue = new ArrayDeque<>();
    private final Deque<Completion> results = new ArrayDeque<>();
    private int lastId;

    enum Result {
        INCOMPLETE,
        SUCCESS,
        FAILURE
    }

    enum Action {

        FORWARD,
        BACKWARD,
        UP,
        DOWN,
        LEFT,
        RIGHT;

        static Action move(String direction) {
            if (direction == null) throw new IllegalArgumentException("missing movement direction");
            return switch (direction.toLowerCase(Locale.ROOT)) {
                case "forward", "ahead", "f" -> FORWARD;
                case "backward", "back", "b" -> BACKWARD;
                case "upward", "up", "u" -> UP;
                case "downward", "down", "d" -> DOWN;
                default -> throw new IllegalArgumentException("invalid movement direction");
            };
        }

        static Action turn(String direction) {
            if (direction == null) throw new IllegalArgumentException("missing rotation direction");
            return switch (direction.toLowerCase(Locale.ROOT)) {
                case "left", "l" -> LEFT;
                case "right", "r" -> RIGHT;
                default -> throw new IllegalArgumentException("invalid rotation direction");
            };
        }
    }

    private record Completion(int id, Result result) {}

    int enqueue(Action action) {
        if (queue.size() >= CAPACITY) return -1;
        // A partial save can lose Last while retaining pending commands. Wire IDs must also stay unambiguous.
        do {
            lastId = lastId == Integer.MAX_VALUE ? 1 : lastId + 1;
        } while (result(lastId & 0xFFFF, true) != null);
        queue.addLast(new Command(lastId, action));
        return lastId;
    }

    int lastId() {
        return lastId;
    }

    int count() {
        return queue.size();
    }

    Result result(int id, boolean shortId) {
        int mask = shortId ? 0xFFFF : -1;
        for (Command command : queue) {
            if ((command.id & mask) == id) return Result.INCOMPLETE;
        }
        for (Completion completion : results) {
            if ((completion.id & mask) == id) return completion.result;
        }
        return null;
    }

    void reset() {
        queue.clear();
        results.clear();
    }

    void stop() {
        // Finish a step that is already in motion so power loss does not leave us straddling a block.
        Command current = queue.peekFirst();
        reset();
        if (current != null && current.started) queue.addFirst(current);
    }

    void tick(RobotEntity robot) {
        Command command = queue.peekFirst();
        if (command == null) return;
        Result result = command.step(robot);
        if (result == Result.INCOMPLETE) return;
        complete(result);
        robot.completed(command.id, result);
    }

    void complete(Result result) {
        Command command = queue.removeFirst();
        if (results.size() >= CAPACITY) results.removeFirst();
        results.addLast(new Completion(command.id, result));
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Last", lastId);
        NBTTagList actions = new NBTTagList();
        for (Command command : queue) actions.appendTag(command.write());
        tag.setTag("Queue", actions);
        NBTTagList history = new NBTTagList();
        for (Completion completion : results) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("Id", completion.id);
            entry.setBoolean("Success", completion.result == Result.SUCCESS);
            history.appendTag(entry);
        }
        tag.setTag("Results", history);
        return tag;
    }

    void read(NBTTagCompound tag) {
        reset();
        lastId = Math.max(0, tag.getInteger("Last"));
        NBTTagList actions = tag.getTagList("Queue", 10);
        for (int i = 0; i < Math.min(CAPACITY, actions.tagCount()); i++) {
            Command command = Command.read(actions.getCompoundTagAt(i), i == 0);
            if (command != null && result(command.id & 0xFFFF, true) == null) queue.addLast(command);
        }
        NBTTagList history = tag.getTagList("Results", 10);
        for (int i = 0; i < Math.min(CAPACITY, history.tagCount()); i++) {
            NBTTagCompound entry = history.getCompoundTagAt(i);
            int id = entry.getInteger("Id");
            if (id > 0 && result(id & 0xFFFF, true) == null)
                results.addLast(new Completion(id, entry.getBoolean("Success") ? Result.SUCCESS : Result.FAILURE));
        }
    }

    /** Signed distance outside the two cells of a step, also valid for negative directions. */
    static long displacement(int position, int start, int direction) {
        long delta = (long) position - start;
        long first = Math.min(0, direction);
        long last = Math.max(0, direction);
        if (delta < first) return delta - first;
        if (delta > last) return delta - last;
        return 0;
    }

    private static final class Command {

        private final int id;
        private final Action action;
        private boolean started;
        private boolean returning;
        private int x;
        private int y;
        private int z;
        private ForgeDirection facing;

        private Command(int id, Action action) {
            this.id = id;
            this.action = action;
        }

        private Result step(RobotEntity robot) {
            if (!started) {
                started = true;
                x = robot.x();
                y = robot.y();
                z = robot.z();
                facing = robot.facing();
            }
            return switch (action) {
                case FORWARD -> move(robot, facing);
                case BACKWARD -> move(robot, facing.getOpposite());
                case UP -> move(robot, ForgeDirection.UP);
                case DOWN -> move(robot, ForgeDirection.DOWN);
                case LEFT -> turn(robot, -90);
                case RIGHT -> turn(robot, 90);
            };
        }

        private Result turn(RobotEntity robot, int quarter) {
            int from = switch (facing) {
                case NORTH -> 180;
                case WEST -> 90;
                case EAST -> -90;
                default -> 0;
            };
            float remaining = MathHelper.wrapAngleTo180_float(from + quarter - robot.rotationYaw);
            robot.rotationYaw += Math.max(-ROTATION_STEP, Math.min(ROTATION_STEP, remaining));
            if (Math.abs(remaining) > ROTATION_STEP) return Result.INCOMPLETE;
            robot.rotationYaw = MathHelper.wrapAngleTo180_float(robot.rotationYaw);
            return Result.SUCCESS;
        }

        private Result move(RobotEntity robot, ForgeDirection direction) {
            // Shift both endpoints after a one-block piston push. This also keeps collision recovery
            // on the shifted path and persists the new origin if the chunk unloads mid-step.
            long ox = displacement(robot.x(), x, direction.offsetX);
            long oy = displacement(robot.y(), y, direction.offsetY);
            long oz = displacement(robot.z(), z, direction.offsetZ);
            if (Math.abs(ox) + Math.abs(oy) + Math.abs(oz) > 1) return Result.FAILURE;
            x += (int) ox;
            y += (int) oy;
            z += (int) oz;
            int tx = returning ? x : x + direction.offsetX;
            int ty = returning ? y : y + direction.offsetY;
            int tz = returning ? z : z + direction.offsetZ;
            if (!robot.worldObj.blockExists(tx, ty, tz) || ty < 0 || ty >= robot.worldObj.getHeight()) {
                return bounce();
            }
            double dx = tx + 0.5 - robot.posX;
            double dy = ty + RobotEntity.BASE_OFFSET - robot.posY;
            double dz = tz + 0.5 - robot.posZ;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            // Never chase a distant target after a teleport.
            if (distance > 1.5) return Result.FAILURE;
            if (distance > EPSILON) {
                double scale = Math.min(1, STEP / distance);
                if (!translate(robot, dx * scale, dy * scale, dz * scale)) return bounce();
                if (distance > STEP + EPSILON) return Result.INCOMPLETE;
            }
            return returning ? Result.FAILURE : Result.SUCCESS;
        }

        private Result bounce() {
            if (returning) return Result.FAILURE;
            returning = true;
            return Result.INCOMPLETE;
        }

        private NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Id", id);
            tag.setString("Action", action.name());
            if (started) {
                tag.setInteger("X", x);
                tag.setInteger("Y", y);
                tag.setInteger("Z", z);
                tag.setByte("Facing", (byte) facing.ordinal());
                tag.setBoolean("Returning", returning);
            }
            return tag;
        }

        private static Command read(NBTTagCompound tag, boolean current) {
            int id = tag.getInteger("Id");
            if (id <= 0) return null;
            Action action;
            try {
                action = Action.valueOf(tag.getString("Action"));
            } catch (IllegalArgumentException ex) {
                return null;
            }
            Command command = new Command(id, action);
            if (current && tag.hasKey("Facing")) {
                if (!tag.hasKey("Facing", 1) || !tag.hasKey("X", 3) || !tag.hasKey("Y", 3) || !tag.hasKey("Z", 3))
                    return null;
                ForgeDirection facing = ForgeDirection.getOrientation(tag.getByte("Facing"));
                if (facing == ForgeDirection.UNKNOWN || facing.offsetY != 0) return null;
                command.facing = facing;
                command.x = tag.getInteger("X");
                command.y = tag.getInteger("Y");
                command.z = tag.getInteger("Z");
                command.returning = tag.getBoolean("Returning");
                command.started = true;
            }
            return command;
        }
    }

    private static boolean translate(RobotEntity robot, double dx, double dy, double dz) {
        double oldX = robot.posX;
        double oldY = robot.posY;
        double oldZ = robot.posZ;
        AxisAlignedBB bounds = robot.boundingBox;
        double top = bounds.maxY;
        AxisAlignedBB platform = AxisAlignedBB.getBoundingBox(
            bounds.minX,
            top - 0.01,
            bounds.minZ,
            bounds.maxX,
            top + Math.max(0, dy) + 0.01,
            bounds.maxZ);
        List<?> riders = robot.worldObj.getEntitiesWithinAABBExcludingEntity(robot, platform);
        if (dy > 0) {
            // Check every passenger before lifting any of them. A ceiling must block ascent even for a
            // player whose own entity canBePushed() hook returns false.
            for (Object value : riders) {
                Entity entity = (Entity) value;
                if (!rider(entity, top)) continue;
                AxisAlignedBB box = entity.boundingBox;
                double lift = top + dy - box.minY;
                if (lift > 0 && !hasClearance(
                    box,
                    lift,
                    robot.worldObj.getCollidingBoundingBoxes(entity, box.addCoord(0, lift, 0)))) return false;
            }
            for (Object value : riders) {
                Entity entity = (Entity) value;
                if (rider(entity, top)) {
                    double lift = top + dy - entity.boundingBox.minY;
                    if (lift > 0) {
                        entity.moveEntity(0, lift, 0);
                        if (entity.boundingBox.minY + EPSILON < top + dy) return false;
                    }
                }
            }
        }
        robot.moveEntity(dx, dy, dz);
        double movedX = robot.posX - oldX;
        double movedY = robot.posY - oldY;
        double movedZ = robot.posZ - oldZ;
        if (dy <= 0) {
            for (Object value : riders) {
                Entity entity = (Entity) value;
                if (rider(entity, top)) entity.moveEntity(movedX, movedY, movedZ);
            }
        }
        return Math.abs(dx - movedX) < EPSILON && Math.abs(dy - movedY) < EPSILON && Math.abs(dz - movedZ) < EPSILON;
    }

    static boolean hasClearance(AxisAlignedBB box, double lift, List<AxisAlignedBB> collisions) {
        for (AxisAlignedBB obstacle : collisions) {
            if (obstacle.calculateYOffset(box, lift) + EPSILON < lift) return false;
        }
        return true;
    }

    private static boolean rider(Entity entity, double top) {
        return !entity.isDead && !(entity instanceof RobotEntity)
            && !entity.noClip
            && entity.ridingEntity == null
            && entity.boundingBox.minY >= top - 0.01;
    }
}
