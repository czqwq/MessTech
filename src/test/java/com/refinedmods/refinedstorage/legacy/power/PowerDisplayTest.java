package com.refinedmods.refinedstorage.legacy.power;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PowerDisplayTest {

    @Test
    public void preservesActionOrderAndZeroCostInDisplayPayload() {
        PowerDisplay.Costs grid = new PowerDisplay.Costs(2, 0, 7);
        PowerDisplay.Costs monitor = new PowerDisplay.Costs(0, 11, Integer.MAX_VALUE);
        ByteBuf packet = Unpooled.buffer();
        try {
            grid.write(packet);
            monitor.write(packet);
            assertEquals(grid, PowerDisplay.Costs.read(packet));
            assertEquals(monitor, PowerDisplay.Costs.read(packet));
            assertFalse(packet.isReadable());
        } finally {
            packet.release();
        }
    }

    @Test
    public void malformedCostsDoNotShiftFollowingDevice() {
        PowerDisplay.Costs monitor = new PowerDisplay.Costs(5, 6, 8);
        ByteBuf packet = Unpooled.buffer();
        try {
            packet.writeInt(5)
                .writeInt(-1)
                .writeInt(9);
            monitor.write(packet);
            assertNull(PowerDisplay.Costs.read(packet));
            assertEquals(monitor, PowerDisplay.Costs.read(packet));
        } finally {
            packet.release();
        }
    }
}
