/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.redstone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.Test;

import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcSide;

public class RedstoneDevicesTest {

    @Test
    public void powerComesFromTheFaceOppositeTheQueryForEveryFacing() {
        // Rows are north, south, west, east. Columns are local down, up, back, front, left, right.
        int[][] worldFaces = { { 0, 1, 3, 2, 5, 4 }, { 0, 1, 2, 3, 4, 5 }, { 0, 1, 5, 4, 2, 3 }, { 0, 1, 4, 5, 3, 2 } };
        int signals = 0x654321;
        for (int facing = 2; facing < 6; facing++) {
            ForgeDirection front = ForgeDirection.getOrientation(facing);
            for (int index = 0; index < 6; index++) {
                int emitting = worldFaces[facing - 2][index];
                assertEquals(
                    emitting,
                    RpcSide.byIndex(index)
                        .toGlobal(front)
                        .ordinal());
                assertEquals(index + 1, RedstoneSignals.forReceiver(signals, front, emitting ^ 1));
            }
        }
        assertEquals(0, RedstoneSignals.forReceiver(signals, ForgeDirection.NORTH, -1));
        assertEquals(0, RedstoneSignals.forReceiver(signals, ForgeDirection.NORTH, 6));
    }

    @Test
    public void clampingIsConfinedToOneFace() {
        for (int face = 0; face < 6; face++) {
            int levels = RedstoneSignals.withLevel(0x765432, face, Integer.MAX_VALUE);
            assertEquals(15, RedstoneSignals.level(levels, face));
            levels = RedstoneSignals.withLevel(levels, face, Integer.MIN_VALUE);
            assertEquals(0, RedstoneSignals.level(levels, face));
            assertEquals(0x765432, RedstoneSignals.withLevel(levels, face, face + 2));
        }
    }

    @Test
    public void tableUpdateChangesOnlySelectedFacesInOneSnapshot() {
        for (int mask = 0; mask <= 63; mask++) {
            int next = RedstoneSignals.merge(0x654321, mask, 0xabcdef);
            for (int side = 0; side < 6; ++side) {
                int expected = (mask & (1 << side)) == 0 ? side + 1 : 15 - side;
                assertEquals(expected, RedstoneSignals.level(next, side));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> RedstoneSignals.merge(0, 64, 0));
        assertThrows(IllegalArgumentException.class, () -> RedstoneSignals.merge(0, 1, -1));
    }

    @Test
    public void anInstalledSilentCardTakesPriorityAndRemovedCardsForgetTheirLevels() {
        NBTTagCompound data = new NBTTagCompound();
        data.setInteger("redstoneOutput11", 0xF1234567);
        data.setInteger("redstoneOutput13", 0xABCDE);
        assertEquals(0, RedstoneDevices.selectCardOutput(data, slot -> true));
        assertEquals(0x234567, RedstoneDevices.selectCardOutput(data, slot -> slot > 10));
        assertEquals(0xABCDE, RedstoneDevices.selectCardOutput(data, slot -> slot == 13));
        assertFalse(data.hasKey("redstoneOutput11"));
        assertEquals(0, RedstoneDevices.selectCardOutput(data, slot -> false));
        assertFalse(data.hasKey("redstoneOutput13"));
    }

    @Test
    public void snapshotsAndEventsAreAvailableWithoutWorkerAccessToTheWorld() throws Exception {
        DeviceTile tile = new DeviceTile();
        tile.data()
            .setInteger("redstoneOutput", 0x654321);
        RedstoneDevice redstone = new RedstoneDevice(tile, -1);
        RpcDevice device = new RpcDevice("redstone-test", "redstone", redstone);
        List<Integer> events = new ArrayList<>();
        IOBusContext context = (code, data) -> {
            assertEquals(1, code);
            return events.add(data);
        };
        redstone.mountIO(context);
        redstone.updateInputs(device, 0xF0);
        redstone.updateInputs(device, 0xF0);
        redstone.updateInputs(device, 0);
        redstone.unmountIO(context);
        redstone.updateInputs(device, 0x90000);
        assertEquals(List.of(0x0F01, 0x0001), events);
        assertEquals(Map.of("side", "left", "oldValue", 4, "value", 9), RedstoneDevice.eventData(4, 4, 9));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        IOOutputStream out = new IOOutputStream(bytes);
        redstone.getRedstoneInput(side(4), out);
        redstone.getRedstoneOutput(side(4), out);
        assertEquals(9, bytes.toByteArray()[0]);
        assertEquals(5, bytes.toByteArray()[1]);
        assertThrows(IllegalArgumentException.class, () -> redstone.getRedstoneInput(side(6), out));
        assertThrows(IllegalArgumentException.class, () -> redstone.getRedstoneOutput(side(255), out));
        assertThrows(EOFException.class, () -> redstone.setRedstoneOutput(side(0)));
        assertThrows(IllegalStateException.class, () -> redstone.setRedstoneOutput(RpcSide.UP, 15));
    }

    private static IOInputStream side(int value) {
        return new IOInputStream(new ByteArrayInputStream(new byte[] { (byte) value }));
    }
}
