package com.MessTech.common.items;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class MEOreStorageDiskTest {

    @Test
    public void separatesOreStagesAndRejectsUnrelatedDictionaryEntries() {
        String[] names = { "oreIron", "crushedIron", "crushedPurifiedIron", "crushedCentrifugedIron", "dustImpureIron",
            "dustPureIron", "gemDiamond", "dustIron" };
        for (int index = 0; index < names.length; index++) {
            for (int meta = -1; meta <= MEOreStorageDisk.TYPE_COUNT; meta++) {
                boolean expected = meta == index + 1 || (meta == 0 && index < 6);
                assertEquals(names[index] + " on " + meta, expected, MEOreStorageDisk.allows(meta, names[index]));
            }
        }
        assertTrue(MEOreStorageDisk.allows(0, "rawOreCopper"));
        assertTrue(MEOreStorageDisk.allows(1, "rawOreCopper"));
        assertFalse(MEOreStorageDisk.allows(0, "unstackableItem"));
        assertFalse(MEOreStorageDisk.allows(0, "ingotIron"));
    }

    @Test
    public void savesExactQuantityAndClearsExtensionWhenBackBelowLong() {
        NBTTagCompound tag = new NBTTagCompound();
        BigInteger max = BigInteger.valueOf(Long.MAX_VALUE);
        BigInteger total = max.add(max)
            .add(BigInteger.ONE);
        MEOreDiskSavedData.writeCount(tag, total);
        assertEquals(Long.MAX_VALUE, tag.getLong("Cnt"));
        assertEquals(total, MEOreDiskSavedData.readCount((NBTTagCompound) tag.copy()));
        MEOreDiskSavedData.writeCount(
            tag,
            total.subtract(max)
                .subtract(BigInteger.TEN));
        assertFalse(tag.hasKey("messtechExactCount"));
        assertEquals(max.subtract(BigInteger.valueOf(9)), MEOreDiskSavedData.readCount(tag));
    }

    @Test
    public void sharesOneIndexPerWorldAndUuid() {
        MEOreDiskSavedData data = new MEOreDiskSavedData("test");
        assertSame(data.open("first"), data.open("first"));
        assertFalse(data.open("first") == data.open("second"));
        assertEquals(
            1,
            data.open("first")
                .status());
        assertFalse(data.isDirty());
    }
}
