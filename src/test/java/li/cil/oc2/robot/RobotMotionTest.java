/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;

import org.junit.Test;

import li.cil.oc2.robot.RobotMotion.Action;
import li.cil.oc2.robot.RobotMotion.Result;

public class RobotMotionTest {

    @Test
    public void pushedStepFollowsTheNearestEndpointWithoutWrappingCoordinates() {
        assertEquals(0, RobotMotion.displacement(12, 12, 1));
        assertEquals(0, RobotMotion.displacement(13, 12, 1));
        assertEquals(1, RobotMotion.displacement(14, 12, 1));
        assertEquals(0, RobotMotion.displacement(-13, -12, -1));
        assertEquals(-1, RobotMotion.displacement(-14, -12, -1));
        assertEquals(1, RobotMotion.displacement(13, 12, 0));
        assertEquals(-1, RobotMotion.displacement(11, 12, 0));
        assertEquals(4294967294L, RobotMotion.displacement(Integer.MAX_VALUE, Integer.MIN_VALUE, 1));
    }

    @Test
    public void directionsFollowTheGuestVocabulary() {
        assertEquals(Action.FORWARD, Action.move("ahead"));
        assertEquals(Action.FORWARD, Action.move("FORWARD"));
        assertEquals(Action.BACKWARD, Action.move("back"));
        assertEquals(Action.BACKWARD, Action.move("b"));
        assertEquals(Action.UP, Action.move("upward"));
        assertEquals(Action.DOWN, Action.move("d"));
        assertEquals(Action.LEFT, Action.turn("left"));
        assertEquals(Action.RIGHT, Action.turn("r"));
        assertThrows(IllegalArgumentException.class, () -> Action.move("left"));
        assertThrows(IllegalArgumentException.class, () -> Action.turn("front"));
        assertThrows(IllegalArgumentException.class, () -> Action.turn(null));
    }

    @Test
    public void boundedQueuePreservesFifoOrderAndRejectsWithoutAllocatingAnId() {
        RobotMotion motion = new RobotMotion();
        for (int id = 1; id <= 16; id++) assertEquals(id, motion.enqueue(Action.FORWARD));
        assertEquals(-1, motion.enqueue(Action.LEFT));
        assertEquals(16, motion.lastId());
        assertEquals(16, motion.count());
        motion.complete(Result.FAILURE);
        assertEquals(17, motion.enqueue(Action.RIGHT));
        assertEquals(Result.FAILURE, motion.result(1, false));
        assertEquals(Result.INCOMPLETE, motion.result(17, false));
        for (int i = 0; i < 16; i++) motion.complete(Result.SUCCESS);
        assertNull(motion.result(1, false));
        assertEquals(Result.SUCCESS, motion.result(2, false));
        assertEquals(Result.SUCCESS, motion.result(17, false));
        assertEquals(0, motion.count());
    }

    @Test
    public void savePreservesCompletedResultsAndResumesOnlyAnActiveStepOnStop() {
        RobotMotion motion = new RobotMotion();
        motion.enqueue(Action.UP);
        motion.complete(Result.SUCCESS);
        motion.enqueue(Action.DOWN);
        motion.complete(Result.FAILURE);
        motion.enqueue(Action.BACKWARD);
        motion.enqueue(Action.LEFT);
        NBTTagCompound data = motion.write();
        NBTTagCompound active = data.getTagList("Queue", 10)
            .getCompoundTagAt(0);
        active.setInteger("X", -89);
        active.setInteger("Y", 60);
        active.setInteger("Z", 5);
        active.setByte("Facing", (byte) 2);
        active.setBoolean("Returning", true);
        RobotMotion restored = new RobotMotion();
        restored.read(data);
        assertEquals(Result.SUCCESS, restored.result(1, false));
        assertEquals(Result.FAILURE, restored.result(2, false));
        assertEquals(Result.INCOMPLETE, restored.result(3, false));
        assertEquals(Result.INCOMPLETE, restored.result(4, false));
        assertEquals(2, restored.count());
        restored.stop();
        assertNull(restored.result(1, false));
        assertNull(restored.result(4, false));
        assertEquals(1, restored.count());
        NBTTagCompound step = restored.write()
            .getTagList("Queue", 10)
            .getCompoundTagAt(0);
        assertEquals(-89, step.getInteger("X"));
        assertEquals(60, step.getInteger("Y"));
        assertEquals(5, step.getInteger("Z"));
        assertEquals("BACKWARD", step.getString("Action"));
        assertTrue(step.getBoolean("Returning"));
        assertEquals(5, restored.enqueue(Action.UP));
    }

    @Test
    public void mlapiTruncatesOnlyTheWireIdAndHlapiUsesTheFullSequence() {
        RobotMotion motion = new RobotMotion();
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("Last", 0xFFFF);
        motion.read(data);
        assertEquals(0x10000, motion.enqueue(Action.RIGHT));
        assertEquals(Result.INCOMPLETE, motion.result(0, true));
        assertNull(motion.result(0, false));
        motion.complete(Result.SUCCESS);
        assertEquals(Result.SUCCESS, motion.result(0, true));
        assertEquals(Result.SUCCESS, motion.result(0x10000, false));
        data.setInteger("Last", Integer.MAX_VALUE);
        motion.read(data);
        assertEquals(1, motion.enqueue(Action.LEFT));
    }

    @Test
    public void malformedQueueEntriesNeverBecomeMovements() {
        RobotMotion motion = new RobotMotion();
        motion.enqueue(Action.DOWN);
        motion.enqueue(Action.LEFT);
        NBTTagCompound data = motion.write();
        data.getTagList("Queue", 10)
            .getCompoundTagAt(0)
            .setByte("Facing", (byte) -1);
        data.getTagList("Queue", 10)
            .getCompoundTagAt(1)
            .setString("Action", "WARP");
        motion.read(data);
        assertEquals(0, motion.count());
        assertEquals(3, motion.enqueue(Action.FORWARD));
    }

    @Test
    public void missingLastIdCannotAliasAnActiveCommandOnTheWire() {
        RobotMotion motion = new RobotMotion();
        motion.enqueue(Action.DOWN);
        motion.enqueue(Action.LEFT);
        NBTTagCompound data = motion.write();
        data.removeTag("Last");
        data.getTagList("Queue", 10)
            .getCompoundTagAt(1)
            .setInteger("Id", 65537);
        motion.read(data);
        assertEquals(1, motion.count());
        assertEquals(2, motion.enqueue(Action.RIGHT));
        assertEquals(Result.INCOMPLETE, motion.result(1, true));
    }

    @Test
    public void partialMotionDataCannotRedirectTheRobotToZero() {
        RobotMotion motion = new RobotMotion();
        motion.enqueue(Action.UP);
        NBTTagCompound data = motion.write();
        data.getTagList("Queue", 10)
            .getCompoundTagAt(0)
            .setByte("Facing", (byte) 2);
        motion.read(data);
        assertEquals(0, motion.count());
    }

    @Test
    public void malformedCalibrationDataIsDiscarded() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("OriginDimension", -1);
        data.setInteger("OriginX", 0);
        data.setInteger("OriginY", 45);
        assertFalse(RobotEntity.validOrigin(data));
        data.setInteger("OriginZ", -126);
        assertTrue(RobotEntity.validOrigin(data));
        data.setInteger("OriginX", Integer.MIN_VALUE);
        assertFalse(RobotEntity.validOrigin(data));
        data.setString("OriginX", "5");
        assertFalse(RobotEntity.validOrigin(data));
    }

    @Test
    public void liftingRequiresClearanceWithoutCountingTheSupportingPlatformAsACeiling() {
        AxisAlignedBB passenger = AxisAlignedBB.getBoundingBox(0.1, 1, 0.1, 0.9, 2.8, 0.9);
        AxisAlignedBB platform = AxisAlignedBB.getBoundingBox(0, 0, 0, 1, 1, 1);
        AxisAlignedBB ceiling = AxisAlignedBB.getBoundingBox(0, 3, 0, 1, 4, 1);
        assertTrue(RobotMotion.hasClearance(passenger, 0.2, List.of(ceiling, platform)));
        assertFalse(RobotMotion.hasClearance(passenger, 0.21, List.of(ceiling, platform)));
        assertTrue(RobotMotion.hasClearance(passenger, 0.21, List.of(platform)));
    }
}
