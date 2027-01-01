package com.MessTech.common.recipe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import WayofTime.alchemicalWizardry.api.alchemy.energy.Reagent;
import WayofTime.alchemicalWizardry.common.summoning.meteor.Meteor;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorComponent;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorReagent;
import WayofTime.alchemicalWizardry.common.summoning.meteor.MeteorReagentRegistry;

public class MTBloodMagicRecipesTest {

    @Test
    public void dividesTheWholeSphereEquallyAcrossOres() {
        int volume = impactPositions(114);
        assertEquals(6_289_117, volume);
        assertEquals(18_607, Math.round(MTMeteorSize.averagePerOre(338)));
        for (int count : new int[] { 1, 63, 338, 501, 1_936 }) {
            Meteor meteor = MTBloodMagicRecipes.createMeteor(null, Collections.nCopies(count, null));
            assertEquals(114, meteor.radius);
            assertEquals(2_147_483_647, meteor.cost);
            assertEquals(0, meteor.fillerChance, 0);
            assertEquals(count, meteor.ores.size());
            assertEquals(count, MeteorComponent.getTotalListWeight(meteor.ores));
            assertEquals(volume, MTMeteorSize.averagePerOre(count) * count, 1e-8);
            for (MeteorComponent ore : meteor.ores) {
                assertTrue(ore.checkForReagent(Collections.emptyList()));
                assertEquals(1, ore.getWeight());
            }
        }
    }

    @Test
    public void validationAndReagentsCannotAddFiller() {
        Meteor meteor = MTBloodMagicRecipes.createMeteor(new ItemStack(new Item()), Collections.nCopies(338, null));
        meteor.validate();
        assertEquals(0, Meteor.getNewFillerChance(meteor.fillerChance, Collections.emptyList()), 0);
        Reagent reagent = new Reagent("messtech_test", 0, 0, 0, 0);
        MeteorReagent effect = new MeteorReagent();
        effect.fillerChanceChange = 20;
        MeteorReagentRegistry.reagents.put(reagent, effect);
        try {
            List<Reagent> reagents = Collections.singletonList(reagent);
            assertTrue(Meteor.getNewFillerChance(10, reagents) > 10);
            assertEquals(0, Meteor.getNewFillerChance(meteor.fillerChance, reagents), 0);
        } finally {
            MeteorReagentRegistry.reagents.remove(reagent);
        }
    }

    @Test
    public void pagesShowEveryOreOnceWithoutFiller() {
        for (int count : new int[] { 1, 63, 64, 126, 338 }) {
            Meteor meteor = MTBloodMagicRecipes.createMeteor(null, Collections.nCopies(count, null));
            meteor.filler = Collections.singletonList(new MeteorComponent(null, 1));
            List<Meteor> pages = MTBloodMagicRecipes.displayPages(meteor);
            assertEquals((count + 62) / 63, pages.size());
            List<MeteorComponent> shown = new ArrayList<>();
            for (Meteor page : pages) {
                assertEquals(meteor.radius, page.radius);
                assertEquals(meteor.cost, page.cost);
                assertEquals(0, page.fillerChance, 0);
                assertEquals(Math.min(63, count - shown.size()), page.ores.size());
                assertTrue(page.filler.isEmpty());
                shown.addAll(page.ores);
            }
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
