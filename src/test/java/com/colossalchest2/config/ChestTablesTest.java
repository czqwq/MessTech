package com.colossalchest2.config;

import static org.junit.Assert.*;

import net.minecraft.util.ResourceLocation;

import org.junit.Test;

import com.colossalchest2.ColossalChests.Tier;
import com.colossalchest2.ColossalChests.Upgrade;
import com.colossalchest2.api.upgrade.ChestUpgrade;

public class ChestTablesTest {

    @Test
    public void shippedTablesSurviveSyncWithoutChangingBuiltinOrderOrLimits() {
        for (ChestUpgrade upgrade : Upgrade.BUILT_IN) ChestTables.load(upgrade.getId(), false);
        for (Tier tier : Tier.BUILT_IN) assertNotNull(tier.id);
        ChestTables server = ChestTables.local();
        ChestTables client = ChestTables.decode(server.encode());
        assertEquals(Tier.BUILT_IN, Tier.ordered(client));
        for (Tier tier : Tier.BUILT_IN) {
            assertEquals(server.getMaterial(tier.id), client.getMaterial(tier.id));
            assertEquals(Tier.BUILT_IN.indexOf(tier), client.getMaxUpgradeCount(Upgrade.DEPTH.getId(), tier.id));
            assertSame(tier, Tier.find(tier.id.toString()));
            assertSame(tier, Tier.find(tier.key()));
        }
        for (ChestUpgrade upgrade : Upgrade.BUILT_IN)
            assertEquals(server.getUpgrade(upgrade.getId()), client.getUpgrade(upgrade.getId()));
        assertEquals(
            10,
            client.getMaterial(Tier.NETHERITE.id)
                .maxSize());
        assertEquals(
            27,
            client.getUpgrade(Upgrade.SLOT_EXPANSION.getId())
                .value());
        assertEquals(0, client.getMaxUpgradeCount(Upgrade.COMPRESSION.getId(), Tier.WOOD.id));
        assertEquals(1, client.getMaxUpgradeCount(Upgrade.COMPRESSION.getId(), Tier.COPPER.id));
    }

    @Test
    public void materialOverridesDefaultButExplicitUpgradeLimitWins() {
        ChestTables tables = ChestTables.decode(
            "{\"material/addon:tin\":{\"upgrade_limits\":{\"addon:deep\":3}},"
                + "\"upgrade/addon:deep\":{\"max_count\":2,\"max_count_by_material\":{\"addon:lead\":4}},"
                + "\"material/addon:lead\":{\"upgrade_limits\":{\"addon:deep\":1}}}");
        ResourceLocation upgrade = new ResourceLocation("addon:deep");
        assertEquals(3, tables.getMaxUpgradeCount(upgrade, new ResourceLocation("addon:tin")));
        assertEquals(4, tables.getMaxUpgradeCount(upgrade, new ResourceLocation("addon:lead")));
        assertEquals(2, tables.getMaxUpgradeCount(upgrade, new ResourceLocation("addon:silver")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void impossibleStructureSizesAreRejected() {
        ChestTables.decode("{\"material/addon:invalid\":{\"max_size\":11}}");
    }
}
