package com.refinedmods.refinedstorage.legacy.wireless;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import com.refinedmods.refinedstorage.legacy.power.DefaultEnergyUsage;
import com.refinedmods.refinedstorage.legacy.wireless.RSShortcuts.Terminal;

public class WirelessLinkTest {

    @Test
    public void multipleCardsShareAPlacementAndSurviveReload() {
        NBTTagCompound node = new NBTTagCompound();
        WirelessLink first = WirelessLink.create(node, -1, 0, 0, -19, UUID.randomUUID());
        NBTTagCompound reloaded = (NBTTagCompound) node.copy();
        WirelessLink other = WirelessLink.create(reloaded, -1, 0, 0, -19, UUID.randomUUID());
        assertEquals(first.identity(), other.identity());
        assertTrue(first.matches(reloaded));
        assertEquals(first, WirelessLink.read(first.write(), true));
        assertEquals(other, WirelessLink.read(other.write(), true));
        assertFalse(first.matches(new NBTTagCompound()));
        NBTTagCompound replacement = new NBTTagCompound();
        WirelessLink.create(replacement, -1, 0, 0, -19, first.binder());
        assertFalse(first.matches(replacement));
    }

    @Test
    public void terminalsAndCardsCannotBeConfused() {
        NBTTagCompound node = new NBTTagCompound();
        WirelessLink terminal = WirelessLink.create(node, 79, -30000000, 255, 29999999, null);
        assertEquals(terminal, WirelessLink.read(terminal.write(), false));
        assertNull(WirelessLink.read(terminal.write(), true));
        WirelessLink card = WirelessLink.create(node, 79, -30000000, 255, 29999999, UUID.randomUUID());
        assertNull(WirelessLink.read(card.write(), false));
        NBTTagCompound tag = card.write();
        tag.removeTag("BinderLeast");
        assertNull(WirelessLink.read(tag, true));
        assertNull(WirelessLink.read(tag, false));
    }

    @Test
    public void highLinksKeepTheirFullCoordinateWhileTargetIsUnloaded() {
        for (int y : new int[] { 255, 256, 512, 1000, 1023 }) {
            WirelessLink link = WirelessLink.create(new NBTTagCompound(), -1, -5, y, 23, UUID.randomUUID());
            assertEquals(link, WirelessLink.read(link.write(), true));
            WirelessLink terminal = WirelessLink.create(new NBTTagCompound(), 88, 0, y, 11, null);
            assertEquals(terminal, WirelessLink.read(terminal.write(), false));
        }
    }

    @Test
    public void malformedTagsNeverFallBackToOverworldOrigin() {
        WirelessLink terminal = WirelessLink.create(new NBTTagCompound(), 0, 0, 0, 0, null);
        for (String part : new String[] { "Dimension", "X", "Y", "Z", "TargetMost", "TargetLeast" }) {
            NBTTagCompound tag = terminal.write();
            tag.removeTag(part);
            assertNull(WirelessLink.read(tag, false));
            tag.setString(part, "0");
            assertNull(WirelessLink.read(tag, false));
        }
        NBTTagCompound tag = terminal.write();
        tag.setInteger("Y", -1);
        assertNull(WirelessLink.read(tag, false));
        tag.setInteger("Y", 1024);
        assertNull(WirelessLink.read(tag, false));
        tag.setInteger("Y", 12);
        tag.setInteger("X", 30000000);
        assertNull(WirelessLink.read(tag, false));
    }

    @Test
    public void rangeUpgradesStackAndCreativeTakesPrecedence() {
        int base = DefaultEnergyUsage.WIRELESS_TRANSMITTER_BASE_RANGE;
        int step = DefaultEnergyUsage.RANGE_UPGRADE_RANGE;
        assertEquals(16, RSWireless.range(base, step, 0, false));
        assertEquals(24, RSWireless.range(base, step, 1, false));
        assertEquals(48, RSWireless.range(base, step, 4, false));
        assertEquals(Integer.MAX_VALUE, RSWireless.range(base, step, 3, true));
        assertEquals(Integer.MAX_VALUE, RSWireless.range(base, Integer.MAX_VALUE, 4, false));
    }

    @Test
    public void coverageIncludesExactBoundaryAndDoesNotOverflowCreativeRadius() {
        assertTrue(RSWireless.covers(0, 0));
        assertTrue(RSWireless.covers(16, 256));
        assertFalse(RSWireless.covers(16, Math.nextUp(256.0)));
        assertTrue(RSWireless.covers(Integer.MAX_VALUE, 2 * 60000000d * 60000000d));
        assertFalse(RSWireless.covers(Integer.MAX_VALUE, Double.NaN));
        assertFalse(RSWireless.covers(Integer.MAX_VALUE, Double.POSITIVE_INFINITY));
    }

    @Test
    public void shortcutsTreatCreativeDevicesAsTheSameCategory() {
        for (Terminal target : Terminal.values()) {
            for (Terminal candidate : Terminal.values()) {
                assertEquals(target == candidate, target.matches(candidate.id));
                assertEquals(target == candidate, target.matches("creative_" + candidate.id));
            }
            assertFalse(target.matches("network_card"));
            assertFalse(target.matches("grid"));
        }
    }
}
