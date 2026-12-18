package com.MessTech.common.pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class ArcaneRefundDataTest {

    @Test
    public void preservesLongRemainderAcrossReloadAndRepeatedBreaks() {
        ArcaneRefundData data = new ArcaneRefundData("test");
        data.add("drop", stack(1, Long.MAX_VALUE));
        data.move("drop", "placed");
        data.move("drop", "duplicate");
        assertFalse(data.contains("duplicate"));
        assertTrue(data.retry("placed", 32, tag -> tag.getLong("Cnt") - 1));
        data.move("placed", "secondDrop");
        data.add("secondDrop", stack(1, Long.MAX_VALUE));

        NBTTagCompound save = new NBTTagCompound();
        data.writeToNBT(save);
        ArcaneRefundData restored = new ArcaneRefundData("test");
        restored.readFromNBT((NBTTagCompound) save.copy());
        List<Long> returned = new ArrayList<>();
        assertFalse(restored.retry("secondDrop", 32, tag -> {
            returned.add(tag.getLong("Cnt"));
            return 0L;
        }));
        assertEquals(List.of(Long.MAX_VALUE - 1, Long.MAX_VALUE), returned);
        assertFalse(restored.contains("secondDrop"));
        assertTrue(restored.isDirty());
    }

    @Test
    public void blockedStackDoesNotStarveOtherTypes() {
        ArcaneRefundData data = new ArcaneRefundData("test");
        data.add("placed", stack(1, 50));
        data.add("position", stack(2, 20));
        data.move("position", "placed");
        assertFalse(data.contains("position"));
        assertTrue(data.retry("placed", 1, tag -> {
            assertEquals(1, tag.getInteger("id"));
            return tag.getLong("Cnt");
        }));
        assertTrue(data.retry("placed", 1, tag -> {
            assertEquals(2, tag.getInteger("id"));
            return 0L;
        }));
        assertFalse(data.retry("placed", 1, tag -> {
            assertEquals(50L, tag.getLong("Cnt"));
            return 0L;
        }));
    }

    private static NBTTagCompound stack(int id, long amount) {
        var tag = new NBTTagCompound();
        tag.setInteger("id", id);
        tag.setLong("Cnt", amount);
        return tag;
    }
}
