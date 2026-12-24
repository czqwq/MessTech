/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

public class EnergyTileTest {

    @Test
    public void cachedFluxConnectionsCannotUseSuspendedTiles() {
        TestTile tile = new TestTile();
        ForgeDirection side = ForgeDirection.NORTH;
        assertTrue(tile.canConnectEnergy(side));
        assertEquals(60, tile.receiveEnergy(side, 100, true));
        assertEquals(40, tile.getEnergyStored(side));
        tile.onChunkUnload();
        assertFalse(tile.canConnectEnergy(side));
        assertEquals(0, tile.receiveEnergy(side, 50, true));
        assertEquals(0, tile.receiveEnergy(side, 50, false));
        assertEquals(0, tile.getMaxEnergyStored(side));
        assertEquals(0, tile.getDemandedEnergy(), 0);
        assertEquals(12.5, tile.injectEnergy(side, 12.5, 32), 0);
        tile.validate();
        assertTrue(tile.canConnectEnergy(side));
        assertEquals(40, tile.getEnergyStored(side));
        tile.invalidate();
        assertFalse(tile.canConnectEnergy(side));
    }

    private static final class TestTile extends EnergyTile {

        @Override
        public int energy() {
            return 40;
        }

        @Override
        public int energyCapacity() {
            return 100;
        }

        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            assertTrue(simulate);
            return Math.min(60, amount);
        }

        @Override
        public boolean consumeEnergy(int amount, boolean simulate) {
            throw new AssertionError("input-only tile must not discharge");
        }
    }
}
