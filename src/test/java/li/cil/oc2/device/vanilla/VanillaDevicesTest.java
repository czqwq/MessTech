/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

public class VanillaDevicesTest {

    @Test
    public void vanillaCallbacksMatchTheGuestMethodTable() {
        checkMethods(
            FurnaceDevice.class,
            "FRNACE",
            "getBurnTime",
            "getBurnDuration",
            "getCookTime",
            "getCookTimeTotal",
            "isBurning");
        checkMethods(BrewingStandDevice.class, "BREW", "getBrewTime", "getFuel");
        checkMethods(BeaconDevice.class, "BEACON", "getLevels", "getPrimaryEffect", "getSecondaryEffect");
        checkMethods(ComparatorDevice.class, "CMPRTR", "getOutputSignal", "getMode", "setMode");
        checkMethods(JukeboxDevice.class, "JUKEBX", "isPlaying", "getSong", "getSongLength", "getElapsed");
        checkMethods(NoteBlockDevice.class, "NOTE", "getNote", "setNote", "getInstrument", "setInstrument");
        checkMethods(SpawnerDevice.class, "SPAWNR", "getEntityType");
        checkMethods(SignDevice.class, "SIGN", "getLine", "setLine", "getColor", "isGlowing", "isReadonly");
        checkMethods(BeehiveDevice.class, "BHIVE", "getHoneyLevel", "getBeeCount", "isSedated");
        checkMethods(ComposterDevice.class, "CMPSTR", "getLevel");
    }

    private static void checkMethods(Class<?> type, String deviceName, String... names) {
        assertEquals(
            deviceName,
            type.getAnnotation(IODeviceDescription.class)
                .name());
        String[] ports = new String[names.length];
        Set<String> rpc = new HashSet<>();
        for (Method method : type.getMethods()) {
            IOCallback io = method.getAnnotation(IOCallback.class);
            if (io != null) {
                assertTrue(io.synchronize());
                assertNull(ports[io.value() - 1]);
                ports[io.value() - 1] = method.getName();
            }
            RpcMethod callback = method.getAnnotation(RpcMethod.class);
            if (callback != null) rpc.add(
                callback.value()
                    .isEmpty() ? method.getName() : callback.value());
        }
        assertArrayEquals(names, ports);
        if (type == SignDevice.class) {
            names[0] = "getText";
            names[1] = "setText";
        }
        Set<String> expected = new HashSet<>(Arrays.asList(names));
        if (type == FurnaceDevice.class) expected.add("getCurrentItemBurnTime");
        if (type == SpawnerDevice.class) expected.add("getSpawningMobName");
        if (type == BeaconDevice.class)
            expected.addAll(Arrays.asList("getPrimaryEffectName", "getSecondaryEffectName"));
        if (type == NoteBlockDevice.class) expected.addAll(Arrays.asList("getPitch", "setPitch", "trigger"));
        assertEquals(expected, rpc);
    }

    @Test
    public void oc1PitchesUseOneBasedIndices() {
        for (int pitch = 1; pitch <= 25; pitch++) assertEquals(pitch - 1, NoteBlockDevice.toNote(pitch));
        assertThrows(IllegalArgumentException.class, () -> NoteBlockDevice.toNote(0));
        assertThrows(IllegalArgumentException.class, () -> NoteBlockDevice.toNote(26));
    }

    @Test
    public void comparatorKeepsPowerAndDirectionWhenSwitchingMode() {
        for (int meta = 0; meta < 16; meta++) {
            assertEquals((meta & 11) + 4, ComparatorDevice.withMode(meta, true));
            assertEquals(meta & 11, ComparatorDevice.withMode(meta, false));
        }
    }

    @Test
    public void legacyRegistryNamesAndSubtypesAreReportedWithoutCreatingAnEntity() {
        assertEquals("minecraft:zombie", SpawnerDevice.entityName("Zombie", null));
        assertEquals("minecraft:cave_spider", SpawnerDevice.entityName("CaveSpider", null));
        assertEquals("example.SomeMob", SpawnerDevice.entityName("example.SomeMob", null));
        NBTTagCompound data = new NBTTagCompound();
        data.setByte("SkeletonType", (byte) 1);
        assertEquals("minecraft:wither_skeleton", SpawnerDevice.entityName("Skeleton", data));
    }

    @Test
    public void signTextRejectsUnsafeOrOversizedInputBeforeWriting() {
        assertEquals("@@@@@@@@@@@@", SignDevice.validate("@@@@@@@@@@@@"));
        for (String line : new String[] { null, "0123456789abc", "\u00e4", "\u00a7cred", "x\ty" }) {
            assertThrows(IllegalArgumentException.class, () -> SignDevice.validate(line));
        }
    }

    @Test
    public void binaryTextIsBoundedAndPrintableAndAbsentValuesStayEmpty() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        IOOutputStream out = new IOOutputStream(bytes);
        VanillaDevice.writeText(out, null);
        assertEquals(0, bytes.size());
        VanillaDevice.writeText(out, "a\u00e4\tb");
        assertEquals("a??b", bytes.toString("US-ASCII"));
        bytes.reset();
        VanillaDevice.writeText(out, new String(new char[512]));
        assertEquals(IOCallback.MAX_DATA_SIZE, bytes.size());
    }

    @Test
    public void vanillaRecordsUseSecondsAndUnknownDurationsAreNotInvented() {
        assertEquals(185, JukeboxDevice.durationSeconds("cat"));
        assertEquals(71, JukeboxDevice.durationSeconds("11"));
        assertEquals(0, JukeboxDevice.durationSeconds("modded"));
    }
}
