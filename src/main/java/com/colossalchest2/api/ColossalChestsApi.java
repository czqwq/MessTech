package com.colossalchest2.api;

import java.util.List;
import java.util.Optional;

import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;

import com.colossalchest2.ChestTile;
import com.colossalchest2.ColossalChests;
import com.colossalchest2.ColossalChests.Tier;
import com.colossalchest2.ColossalChests.Upgrade;
import com.colossalchest2.api.upgrade.ChestUpgrade;
import com.colossalchest2.config.ChestTables;

/** Register from the owning mod's preInit so Forge assigns its own registry namespace. */
public final class ColossalChestsApi {

    private static final ColossalChestsApi INSTANCE = new ColossalChestsApi();

    private ColossalChestsApi() {}

    public static ColossalChestsApi get() {
        return INSTANCE;
    }

    public Tier registerMaterial(ResourceLocation id) {
        return ColossalChests.registerMaterial(id);
    }

    public void registerUpgrade(ChestUpgrade upgrade) {
        ColossalChests.registerUpgrade(upgrade);
    }

    public List<ChestUpgrade> getUpgrades() {
        return Upgrade.values();
    }

    public ChestUpgrade getUpgrade(ResourceLocation id) {
        for (ChestUpgrade upgrade : getUpgrades()) if (upgrade.getId()
            .equals(id)) return upgrade;
        return null;
    }

    public List<Tier> getMaterials() {
        return Tier.ordered(ChestTables.local());
    }

    public MaterialProperties getMaterialProperties(ResourceLocation id) {
        return ChestTables.local()
            .getMaterial(id);
    }

    public UpgradeProperties getUpgradeProperties(ResourceLocation id) {
        return ChestTables.local()
            .getUpgrade(id);
    }

    public int getMaxUpgradeCount(ResourceLocation upgrade, ResourceLocation material) {
        return ChestTables.local()
            .getMaxUpgradeCount(upgrade, material);
    }

    /** Reuse the loaded chunk's tile index. Multiple changes are coalesced by the core. */
    public void requestValidationNear(World world, int x, int y, int z) {
        if (world.isRemote) return;
        for (int cx = (x - 9) >> 4; cx <= (x + 9) >> 4; cx++) {
            for (int cz = (z - 9) >> 4; cz <= (z + 9) >> 4; cz++) {
                if (!world.getChunkProvider()
                    .chunkExists(cx, cz)) continue;
                for (Object tile : world.getChunkFromChunkCoords(cx, cz).chunkTileEntityMap.values()) {
                    if (tile instanceof com.colossalchest2.CoreTile core && Math.abs(core.xCoord - x) <= 9
                        && Math.abs(core.yCoord - y) <= 9
                        && Math.abs(core.zCoord - z) <= 9) core.requestValidation();
                }
            }
        }
    }

    public Optional<IChest> getChest(World world, int x, int y, int z) {
        if (world == null || !world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof ChestTile tile))
            return Optional.empty();
        return Optional.ofNullable(tile.core());
    }
}
