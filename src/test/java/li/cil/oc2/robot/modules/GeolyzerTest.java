/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class GeolyzerTest {

    @Test
    public void preservesNativeMachineAndCropFieldsWithoutSharingMutableData() {
        String[] sensor = { "Running", "§a123 EU" };
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", "gregtech:machine");
        input.put("facing", "NORTH");
        input.put("machineType", "Input Bus");
        input.put("metaId", "MTEHatchInputBusME");
        input.put("gtMetaId", 1001);
        input.put("crop:name", "wheat");
        input.put("crop:roots", 2);
        input.put("crop:weedex", 5);
        input.put("growth", 0.5f);
        assertEquals(input, Geolyzer.publicData(input));
        input.put("sensorInformation", sensor);
        Map<String, Object> result = Geolyzer.publicData(input);
        sensor[0] = "changed";
        assertArrayEquals(new String[] { "Running", "§a123 EU" }, (String[]) result.get("sensorInformation"));
    }

    @Test
    public void eventCannotExportNbtOrUnboundedAddonData() {
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("metadata", 3);
        input.put("hardness", Float.NaN);
        input.put("color", Double.POSITIVE_INFINITY);
        input.put("name", new NBTTagCompound());
        input.put("nbt", "private");
        input.put("crop:customData", Map.of("value", 1));
        input.put("crop:name", "x".repeat(1025));
        input.put("gtMetaId", new Object());
        input.put("sensorInformation", new Object[] { new NBTTagCompound() });
        assertEquals(Map.of("metadata", 3), Geolyzer.publicData(input));
        input.put("sensorInformation", new String[257]);
        assertEquals(Map.of("metadata", 3), Geolyzer.publicData(input));
        input.put("sensorInformation", new String[] { "x".repeat(16385) });
        assertEquals(Map.of("metadata", 3), Geolyzer.publicData(input));
    }

    @Test
    public void unknownGregTechBuildsNeverUsePrivateDepositData() {
        assertTrue(Geolyzer.supportedGT("5.09.54.264"));
        assertTrue(Geolyzer.supportedGT("5.09.54.265"));
        assertFalse(Geolyzer.supportedGT("5.09.54.265-fork"));
        assertFalse(Geolyzer.supportedGT("5.09.54.266"));
        assertFalse(Geolyzer.supportedGT(null));
    }

    @Test
    public void reportsCurrentOutputIncludingTheGTDepletionThreshold() {
        assertEquals(0, UndergroundFluids.output(-1));
        assertEquals(0, UndergroundFluids.output(0));
        assertEquals(0, UndergroundFluids.output(4999));
        assertEquals(0, UndergroundFluids.output(5000));
        assertEquals(1, UndergroundFluids.output(5001));
        assertEquals(1, UndergroundFluids.output(9999));
        assertEquals(2, UndergroundFluids.output(10000));
        assertEquals(429496, UndergroundFluids.output(Integer.MAX_VALUE));
    }
}
