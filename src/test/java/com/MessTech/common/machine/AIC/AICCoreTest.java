package com.MessTech.common.machine.AIC;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.FloatBuffer;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.gtnewhorizon.structurelib.alignment.enumerable.ExtendedFacing;
import com.gtnewhorizon.structurelib.util.Vec3Impl;

public class AICCoreTest {

    @Test
    public void ringVerticesFollowStructureInEveryOrientation() {
        FloatBuffer transform = FloatBuffer.allocate(16);
        for (ExtendedFacing facing : ExtendedFacing.VALUES) {
            AICRingStructure.writeTransform(facing, transform);
            assertEquals(16, transform.remaining());
            // An off-axis point on the first ring. Model Y is up, raw Z is reversed before StructureLib scans.
            Vec3Impl expected = facing.getWorldOffset(new Vec3Impl(-13, -7, 12));
            int[] xyz = { expected.get0(), expected.get1(), expected.get2() };
            for (int i = 0; i < xyz.length; i++) {
                float actual = -13 * transform.get(i) + 7 * transform.get(i + 4)
                    - 12 * transform.get(i + 8)
                    + transform.get(i + 12);
                assertEquals(facing.name(), xyz[i], actual, 0F);
            }
        }
    }

    @Test
    public void deferredRemovalRequiresTheSameAnchorAndControllerAfterReload() {
        AICCoreRemovals pending = new AICCoreRemovals("test");
        pending.schedule(-17L, 123L);
        pending.schedule(31L, 456L);
        NBTTagCompound saved = new NBTTagCompound();
        pending.writeToNBT(saved);
        AICCoreRemovals restored = new AICCoreRemovals("test");
        restored.readFromNBT(saved);
        assertFalse(restored.consume(-17L, 456L));
        assertFalse(restored.consume(31L, 123L));
        assertTrue(restored.consume(-17L, 123L));
        assertFalse(restored.consume(-17L, 123L));
        assertTrue(restored.consume(31L, 456L));
    }
}
