/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc2.Config;
import li.cil.oc2.robot.RobotEntity;

public class RobotBatteryItemTest {

    @Test
    public void fluxAndRobotChargersShareOneInputOnlyBalance() {
        RobotBatteryItem battery = new RobotBatteryItem();
        ItemStack robot = new ItemStack(battery);
        int capacity = battery.getMaxEnergyStored(robot);
        assertEquals(Config.robotEnergyStorage, capacity);
        assertEquals(capacity, battery.receiveEnergy(robot, Integer.MAX_VALUE, true));
        assertFalse(robot.hasTagCompound());
        assertEquals(13, battery.receiveEnergy(robot, 13, false));
        assertEquals(13, RobotEntity.itemEnergy(robot));
        assertEquals(31, RobotEntity.chargeItem(robot, 31, false));
        assertEquals(44, battery.getEnergyStored(robot));
        assertEquals(0, battery.extractEnergy(robot, 10, true));
        assertEquals(0, battery.extractEnergy(robot, 10, false));
        assertEquals(capacity - 44, battery.receiveEnergy(robot, Integer.MAX_VALUE, false));
        assertEquals(capacity, battery.getEnergyStored(robot));
        assertEquals(0, battery.receiveEnergy(robot, 1, false));
        assertFalse(
            robot.getTagCompound()
                .hasKey("Energy"));
    }

    @Test
    public void badStackOrNbtIsNeverRewritten() {
        RobotBatteryItem battery = new RobotBatteryItem();
        ItemStack robot = new ItemStack(battery, 2);
        assertEquals(0, battery.receiveEnergy(robot, 20, false));
        assertFalse(robot.hasTagCompound());
        robot.stackSize = 1;
        assertEquals(0, battery.receiveEnergy(robot, -1, false));
        NBTTagCompound root = new NBTTagCompound();
        root.setString("Robot", "retain me");
        robot.setTagCompound(root);
        assertEquals(0, battery.receiveEnergy(robot, 20, false));
        assertEquals(
            "retain me",
            robot.getTagCompound()
                .getString("Robot"));
        NBTTagCompound data = new NBTTagCompound();
        data.setString("Energy", "retain me too");
        root.setTag("Robot", data);
        assertEquals(0, battery.receiveEnergy(robot, 20, false));
        assertTrue(
            robot.getTagCompound()
                .getCompoundTag("Robot")
                .hasKey("Energy", 8));
    }
}
