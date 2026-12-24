package com.refinedmods.refinedstorage.legacy.grid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GridQueryTest {

    private record Row(String names, String mods, String ores, String tooltip, long amount) implements GridQuery.Row {}

    private static final Row IRON = new Row(
        "铁锭\niron ingot\nminecraft:iron_ingot",
        "minecraft",
        "ingotiron",
        "fe",
        128);
    private static final Row DUST = new Row(
        "铁粉\ngregtech:gt.metaitem.01",
        "gregtech",
        "dustiron",
        "fe",
        Long.MAX_VALUE);

    @Test
    public void attributesGroupsImplicitAndAndBooleanPrecedence() {
        assertTrue(
            GridQuery.parse("铁 (@Minecraft || @gt) !#dust $Fe =128")
                .test(IRON));
        assertFalse(
            GridQuery.parse("铁 (@Minecraft || @gt) !#dust $Fe =128")
                .test(DUST));
        assertTrue(
            GridQuery.parse("@mine || @gt && #dust")
                .test(IRON));
        assertFalse(
            GridQuery.parse("(@mine || @gt) && #dust")
                .test(IRON));
        assertTrue(
            GridQuery.parse("\"Iron Ingot\" >=128 <129")
                .test(IRON));
        assertTrue(
            GridQuery.parse("gregtech:gt.metaitem.01")
                .test(DUST));
        assertTrue(
            GridQuery.parse("  ")
                .test(DUST));
    }

    @Test
    public void registryNamesWorkInsideBooleanQueriesWithoutBreakingStrings() {
        assertTrue(
            GridQuery.parse("gregtech:gt.metaitem.01 #dustiron >64")
                .test(DUST));
        assertFalse(
            GridQuery.parse("gregtech:gt.metaitem.01 #dustiron <64")
                .test(DUST));
        assertTrue(
            GridQuery.parse("(minecraft:iron_ingot || @gt) $fe")
                .test(IRON));
        assertTrue(
            GridQuery.parse("\"iron ingot\" !gregtech:gt.metaitem.01")
                .test(IRON));
        assertTrue(
            GridQuery.parse("@some-mod && $fe")
                .test(new Row("", "some-mod", "", "fe", 1)));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse("\"unclosed"));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse(">=3.5 @gt"));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse("gregtech:gt.metaitem.01 ||"));
    }

    @Test
    public void countsDoNotNarrowOrWrap() {
        assertTrue(
            GridQuery.parse(">2147483647 =9223372036854775807")
                .test(DUST));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse(">9223372036854775808"));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse(">=3.5"));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse("(@mine ||"));
        assertThrows(IllegalArgumentException.class, () -> GridQuery.parse("@"));
    }

    @Test
    public void slotLabelsAndRequestArithmeticHandleLimits() {
        assertEquals("9.2E", GridAmounts.compact(Long.MAX_VALUE, false));
        assertEquals("9.2PB", GridAmounts.compact(Long.MAX_VALUE, true));
        assertEquals("999mB", GridAmounts.compact(999, true));
        assertEquals("1.2B", GridAmounts.compact(1250, true));
        assertEquals("999", GridAmounts.compact(999, false));
        assertEquals("1K", GridAmounts.compact(1000, false));
        assertEquals(Integer.MAX_VALUE, GridAmounts.adjusted(Integer.MAX_VALUE - 5, 64));
        assertEquals(1, GridAmounts.adjusted(1, -64));
        assertEquals(0, GridAmounts.parse("2147483648"));
        assertEquals(0, GridAmounts.parse("-10"));
        assertEquals(0, GridAmounts.parse(""));
    }

    @Test
    public void extractionIsBoundedByStoredStackAndExplicitRequest() {
        assertEquals(32, GridAmounts.take(Long.MAX_VALUE, 64, true, Integer.MAX_VALUE));
        assertEquals(2, GridAmounts.take(5, 64, true, 64));
        assertEquals(1, GridAmounts.take(1, 64, true, 64));
        assertEquals(1, GridAmounts.take(100, 64, false, 1));
        assertEquals(0, GridAmounts.take(100, 64, false, -1));
        assertEquals(0, GridAmounts.take(0, 64, true, 1));
    }
}
