/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class TransposerRateTest {

    @Test
    public void preservesZeroOrCustomRatesOnlyWhenTheyAreTypedAndNonnegative() {
        NBTTagCompound item = new NBTTagCompound();
        NBTTagCompound tile = new NBTTagCompound();
        item.setLong(TransposerRate.KEY, 9000L);
        TransposerRate.copy(item, tile);
        assertFalse(tile.hasKey(TransposerRate.KEY));
        item.setInteger(TransposerRate.KEY, -1);
        TransposerRate.copy(item, tile);
        assertFalse(tile.hasKey(TransposerRate.KEY));
        item.setString("other", "unrelated");
        for (int rate : new int[] { 0, 16000, 64000 }) {
            item.setInteger(TransposerRate.KEY, rate);
            TransposerRate.copy(item, tile);
            NBTTagCompound drop = new NBTTagCompound();
            TransposerRate.copy(tile, drop);
            assertEquals(rate, TransposerRate.get(drop));
            assertFalse(drop.hasKey("other"));
        }
    }
}
