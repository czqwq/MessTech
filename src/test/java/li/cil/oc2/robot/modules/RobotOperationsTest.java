/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

public class RobotOperationsTest {

    @Test
    public void equipUsesAnIndependentSlotAndNeverSplitsOrTruncates() {
        InventoryBasic cargo = new InventoryBasic("cargo", false, 2);
        InventoryBasic tool = new InventoryBasic("tool", false, 1);
        ItemStack pick = new ItemStack(new Item().setMaxStackSize(1), 1, 17);
        ItemStack blocks = new ItemStack(new Item(), 64);
        cargo.setInventorySlotContents(1, pick);
        assertTrue(InventoryOperationsModule.swapEquipment(cargo, 1, tool));
        assertSame(pick, tool.getStackInSlot(0));
        assertNull(cargo.getStackInSlot(1));
        cargo.setInventorySlotContents(0, blocks);
        assertTrue(InventoryOperationsModule.swapEquipment(cargo, 0, tool));
        assertSame(pick, cargo.getStackInSlot(0));
        assertSame(blocks, tool.getStackInSlot(0));
        pick.stackSize = 2;
        assertFalse(InventoryOperationsModule.swapEquipment(cargo, 0, tool));
        assertSame(pick, cargo.getStackInSlot(0));
        assertEquals(64, tool.getStackInSlot(0).stackSize);
        assertThrows(IllegalArgumentException.class, () -> InventoryOperationsModule.swapEquipment(cargo, 2, tool));
    }

    @Test
    public void ocFacesRotateWithTheRobot() {
        ForgeDirection[] facing = { ForgeDirection.NORTH, ForgeDirection.EAST, ForgeDirection.SOUTH,
            ForgeDirection.WEST };
        for (int i = 0; i < facing.length; ++i) {
            ForgeDirection front = facing[i];
            ForgeDirection right = facing[(i + 1) % 4];
            assertEquals(front, BlockOperationsModule.clickedFace(front, front, -1, true));
            assertEquals(front.getOpposite(), BlockOperationsModule.clickedFace(front, front, -1, false));
            assertEquals(right, BlockOperationsModule.clickedFace(front, front, 4, true));
            assertEquals(right.getOpposite(), BlockOperationsModule.clickedFace(front, front, 5, true));
            assertEquals(right, BlockOperationsModule.clickedFace(front, front, 5, false));
            assertEquals(ForgeDirection.DOWN, BlockOperationsModule.clickedFace(front, front, 1, false));
            assertThrows(
                IllegalArgumentException.class,
                () -> BlockOperationsModule.clickedFace(front, front, 2, false));
            assertThrows(
                IllegalArgumentException.class,
                () -> BlockOperationsModule.clickedFace(front, front, 6, true));
        }
    }

    @Test
    public void obstructionRecoveryNeverTargetsAnInitialBlockOrRetriesAfterDenial() {
        RobotObstructions state = new RobotObstructions();
        assertFalse(state.transition(false));
        assertFalse(state.transition(true));
        assertTrue(state.transition(false));
        assertFalse(state.transition(false));
        assertFalse(state.transition(true));
        state.reset();
        assertFalse(state.transition(false));
    }
}
