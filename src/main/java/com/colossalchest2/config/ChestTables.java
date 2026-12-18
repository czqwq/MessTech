package com.colossalchest2.config;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import net.minecraft.util.ResourceLocation;

import com.colossalchest2.api.MaterialProperties;
import com.colossalchest2.api.UpgradeProperties;
import com.google.common.collect.ImmutableMap;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Load the same per-owner material and upgrade JSON layout as the original mod. */
public final class ChestTables {

    private static final ChestTables LOCAL = new ChestTables();
    private final Map<ResourceLocation, MaterialProperties> materials = new HashMap<>();
    private final Map<ResourceLocation, UpgradeProperties> upgrades = new HashMap<>();
    private final JsonObject files = new JsonObject();

    public static ChestTables local() {
        return LOCAL;
    }

    public MaterialProperties getMaterial(ResourceLocation id) {
        return materials.getOrDefault(id, MaterialProperties.DEFAULT);
    }

    public UpgradeProperties getUpgrade(ResourceLocation id) {
        return upgrades.getOrDefault(id, UpgradeProperties.DISABLED);
    }

    public int getMaxUpgradeCount(ResourceLocation upgrade, ResourceLocation material) {
        UpgradeProperties p = getUpgrade(upgrade);
        return p.maxCountByMaterial()
            .getOrDefault(
                material,
                getMaterial(material).upgradeLimits()
                    .getOrDefault(upgrade, p.maxCount()));
    }

    public static void load(ResourceLocation id, boolean material) {
        String kind = material ? "material" : "upgrade";
        String path = "/data/" + id
            .getResourceDomain() + "/colossalchests2/" + kind + "/" + id.getResourcePath() + ".json";
        try (InputStream stream = ChestTables.class.getResourceAsStream(path)) {
            if (stream == null) {
                if (id.getResourceDomain()
                    .equals("colossalchests2")) throw new IllegalStateException("Missing " + path);
                return;
            }
            JsonObject entry = new JsonParser().parse(new InputStreamReader(stream, StandardCharsets.UTF_8))
                .getAsJsonObject();
            LOCAL.read(id, material, entry);
            LOCAL.files.add(kind + "/" + id, entry);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid chest data " + path, ex);
        }
    }

    String encode() {
        return files.toString();
    }

    static ChestTables decode(String data) {
        ChestTables result = new ChestTables();
        for (Map.Entry<String, JsonElement> entry : new JsonParser().parse(data)
            .getAsJsonObject()
            .entrySet()) {
            String[] key = entry.getKey()
                .split("/", 2);
            result.read(
                new ResourceLocation(key[1]),
                key[0].equals("material"),
                entry.getValue()
                    .getAsJsonObject());
        }
        return result;
    }

    private static int bounded(long value, int min, int max) {
        if (value < min || value > max) throw new IllegalArgumentException("Chest setting out of range: " + value);
        return (int) value;
    }

    private static Map<ResourceLocation, Integer> limits(JsonObject obj, String name) {
        if (!obj.has(name)) return Map.of();
        ImmutableMap.Builder<ResourceLocation, Integer> result = ImmutableMap.builder();
        for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject(name)
            .entrySet())
            result.put(
                new ResourceLocation(e.getKey()),
                bounded(
                    e.getValue()
                        .getAsLong(),
                    0,
                    64));
        return result.build();
    }

    private void read(ResourceLocation id, boolean material, JsonObject obj) {
        if (material) {
            materials.put(
                id,
                new MaterialProperties(
                    obj.has("upgrade_slots") ? bounded(
                        obj.get("upgrade_slots")
                            .getAsLong(),
                        0,
                        64) : 1,
                    obj.has("max_size") ? bounded(
                        obj.get("max_size")
                            .getAsLong(),
                        2,
                        10) : 3,
                    obj.has("blast_resistant") && obj.get("blast_resistant")
                        .getAsBoolean(),
                    limits(obj, "upgrade_limits"),
                    obj.has("after") ? Optional.of(
                        new ResourceLocation(
                            obj.get("after")
                                .getAsString()))
                        : Optional.empty()));
        } else {
            long value = obj.has("value") ? obj.get("value")
                .getAsLong() : 1;
            if (value < 1) throw new IllegalArgumentException("Invalid strength for " + id);
            upgrades.put(
                id,
                new UpgradeProperties(
                    obj.has("max_count") ? bounded(
                        obj.get("max_count")
                            .getAsLong(),
                        0,
                        64) : 1,
                    limits(obj, "max_count_by_material"),
                    value));
        }
    }
}
