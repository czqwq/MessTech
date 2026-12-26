package com.MessTech.common.recipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

import WayofTime.alchemicalWizardry.common.summoning.meteor.Meteor;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorComponent;

public class MTBloodMagicRecipesTest {

    @Test
    public void keepsRadius114UntilTheOrePoolOutgrowsTheSphere() {
        int volume = impactPositions(114);
        assertEquals(6_289_117, volume);
        int maxOres = volume / 3_250;
        assertEquals(
            114,
            MTMeteorSize.forOres(1)
                .radius());
        assertEquals(
            5_190_617,
            MTMeteorSize.forOres(338)
                .fillerBlocks());
        MTMeteorSize full = MTMeteorSize.forOres(maxOres);
        assertEquals(114, full.radius());
        assertEquals(volume, full.volume());
        MTMeteorSize expanded = MTMeteorSize.forOres(maxOres + 1);
        assertEquals(115, expanded.radius());
        assertEquals(impactPositions(115), expanded.volume());
    }

    @Test
    public void chargesMaxLpAndAverages3250PerOreWithoutReagents() {
        for (int count : new int[] { 1, 55, 338, 501, 1_936 }) {
            Meteor meteor = MTBloodMagicRecipes.createMeteor(null, Collections.nCopies(count, null));
            assertEquals(2_147_483_647, meteor.cost);
            int total = MeteorComponent.getTotalListWeight(meteor.ores);
            float filler = Meteor.getNewFillerChance(meteor.fillerChance, Collections.emptyList());
            double blocks = impactPositions(meteor.radius) * (1 - filler / 100.0);
            assertEquals(count, meteor.ores.size());
            // Rounding Blood Magic's floating-point percentage costs at most a fraction of one block in the sphere.
            assertEquals(3_250.0 * count, blocks, 0.25);
            for (MeteorComponent ore : meteor.ores) {
                assertTrue(ore.checkForReagent(Collections.emptyList()));
                assertEquals(3_250, blocks * ore.getWeight() / total, 0.25 / count);
            }
        }
    }

    @Test
    public void pagesShowEveryOreOnceAndKeepFillerOnLastPage() {
        for (int count : new int[] { 1, 54, 55, 108, 338 }) {
            Meteor meteor = MTBloodMagicRecipes.createMeteor(null, Collections.nCopies(count, null));
            meteor.filler = Collections.singletonList(new MeteorComponent(null, 1));
            List<Meteor> pages = MTBloodMagicRecipes.displayPages(meteor);
            assertEquals((count + 53) / 54, pages.size());
            List<MeteorComponent> shown = new ArrayList<>();
            for (Meteor page : pages) {
                assertEquals(meteor.radius, page.radius);
                assertEquals(meteor.cost, page.cost);
                assertEquals(meteor.fillerChance, page.fillerChance, 0);
                assertTrue(!page.ores.isEmpty() && page.ores.size() <= 54);
                if (page != pages.get(pages.size() - 1)) assertTrue(page.filler.isEmpty());
                shown.addAll(page.ores);
            }
            assertSame(meteor.filler, pages.get(pages.size() - 1).filler);
            assertEquals(count, meteor.ores.size());
            assertEquals(meteor.ores, shown);
        }
    }

    // Independent enumeration using the impact loop's original float comparison.
    private static int impactPositions(int radius) {
        int count = 0;
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z < (radius + 0.5F) * (radius + 0.5F)) count++;
                }
            }
        }
        return count;
    }
}
