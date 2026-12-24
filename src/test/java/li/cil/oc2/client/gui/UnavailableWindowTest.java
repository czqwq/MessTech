/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.gui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraft.item.ItemStack;

import org.junit.Test;

public class UnavailableWindowTest {

    @Test
    public void lateMachineWindowsDiscardFullAndIncrementalUpdates() {
        for (int count : new int[] { 0, 50, 61 }) {
            UnavailableWindow missing = new UnavailableWindow();
            assertFalse(missing.mayClose(missing));
            // OpenGuiHandler assigns the id after displaying the screen, before S30 and S2F arrive.
            missing.windowId = 12;
            missing.putStacksInSlots(new ItemStack[count]);
            for (int i = 0; i < count; i++) missing.putStackInSlot(i, null);
            missing.updateProgressBar(2, 45);
            assertTrue(missing.inventorySlots.isEmpty());
            assertTrue(missing.mayClose(missing));
            UnavailableWindow replacement = new UnavailableWindow();
            replacement.windowId = missing.windowId;
            assertFalse(missing.mayClose(replacement));
        }
    }
}
