/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import static org.junit.Assert.assertEquals;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class ContentTest {

    @Test
    public void readsBankCapacityFromLegacyAndModernTagsWithinVmLimits() {
        NBTTagCompound root = new NBTTagCompound();
        int fallback = 2 << 20;
        assertEquals(fallback, Content.memoryCapacity(root, fallback));
        NBTTagCompound modern = new NBTTagCompound();
        root.setTag("oc2", modern);
        modern.setInteger("capacity", 12 << 20);
        assertEquals(12 << 20, Content.memoryCapacity(root, fallback));
        modern.setLong("capacity", 8192L);
        assertEquals(fallback, Content.memoryCapacity(root, fallback));
        modern.setInteger("capacity", 8192);
        root.setInteger("oc2Capacity", 3 << 20);
        assertEquals(3 << 20, Content.memoryCapacity(root, fallback));
        for (int invalid : new int[] { -1, 0, 4095, 4097, Config.MAX_MEMORY_BANK_SIZE + 4, Integer.MAX_VALUE }) {
            root.setInteger("oc2Capacity", invalid);
            assertEquals(fallback, Content.memoryCapacity(root, fallback));
        }
        for (int size : new int[] { 4096, 4100, Config.MAX_MEMORY_BANK_SIZE }) {
            root.setInteger("oc2Capacity", size);
            assertEquals(size, Content.memoryCapacity(root, fallback));
        }
    }
}
