package com.GTLeisure.common.migration;

import java.io.File;

import net.minecraft.item.Item;
import net.minecraftforge.common.config.Configuration;

import com.GTLeisure.GTLeisure;
import com.GTLeisure.common.wireless.WirelessNetworkBindingTool;
import com.GTLeisure.common.wireless.WirelessNetworkCoreBlock;

import cpw.mods.fml.common.event.FMLMissingMappingsEvent;
import cpw.mods.fml.common.event.FMLMissingMappingsEvent.Action;
import cpw.mods.fml.common.event.FMLMissingMappingsEvent.MissingMapping;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.registry.GameRegistry;

/**
 * Automatic upgrade path from the build where the wireless ME network was still registered by MessTech.
 *
 * <ul>
 * <li>old logical block/item ids are remapped by Forge's missing-mapping event to the new {@code gtleisure} items;</li>
 * <li>the old MessTech tile-entity id is registered as an alternative id by
 * {@code WirelessContent#registerBlocks()};</li>
 * <li>{@code messtech_wireless_me_networks.dat} is copied to {@code gtleisure_wireless_me_networks.dat} by
 * {@code WirelessSavedData#get(MinecraftServer)};</li>
 * <li>the old {@code [wireless]} value in {@code MessTech.cfg} is copied into {@code GTLeisure.cfg} before the new
 * config is registered, without touching the old file.</li>
 * </ul>
 */
public final class LegacyWirelessMigration {

    public static final String LEGACY_MOD_ID = "MessTech";
    public static final String LEGACY_CORE_NAME = "wirelessNetworkCore";
    public static final String LEGACY_TOOL_NAME = "WirelessNetworkBindingTool";

    private static final String LEGACY_CONFIG_FILE = "MessTech.cfg";
    private static final String LEGACY_CONFIG_FILE_LOWER = "messtech.cfg";
    private static final String NEW_CONFIG_FILE = "GTLeisure.cfg";
    private static final String WIRELESS_CATEGORY = "wireless";
    private static final String NETWORK_LIMIT_KEY = "NETWORK_LIMIT_PER_PLAYER";
    private static final int DEFAULT_NETWORK_LIMIT = 5;
    private static final int MIN_NETWORK_LIMIT = -1;
    private static final int MAX_NETWORK_LIMIT = 1000;

    private LegacyWirelessMigration() {}

    /** Copies the old {@code MessTech.cfg} wireless limit to a fresh {@code GTLeisure.cfg}, once. */
    public static void migrateConfig(FMLPreInitializationEvent event) {
        File configDir = event.getModConfigurationDirectory();
        if (configDir == null) return;

        File target = new File(configDir, NEW_CONFIG_FILE);
        if (target.isFile()) return;

        File legacy = new File(configDir, LEGACY_CONFIG_FILE);
        if (!legacy.isFile()) legacy = new File(configDir, LEGACY_CONFIG_FILE_LOWER);
        if (!legacy.isFile()) return;

        Configuration oldConfig = new Configuration(legacy);
        oldConfig.load();
        if (!oldConfig.hasCategory(WIRELESS_CATEGORY) || !oldConfig.getCategory(WIRELESS_CATEGORY)
            .containsKey(NETWORK_LIMIT_KEY)) {
            return;
        }

        int limit = oldConfig.getInt(
            NETWORK_LIMIT_KEY,
            WIRELESS_CATEGORY,
            DEFAULT_NETWORK_LIMIT,
            MIN_NETWORK_LIMIT,
            MAX_NETWORK_LIMIT,
            "Maximum number of wireless ME networks one player may create (-1 = no limit). Reaching the limit does not stop the player from using networks that were shared with them: it only blocks the create button.");

        Configuration newConfig = new Configuration(target);
        newConfig.load();
        newConfig.get(
            WIRELESS_CATEGORY,
            NETWORK_LIMIT_KEY,
            limit,
            "Maximum number of wireless ME networks one player may create (-1 = no limit). Reaching the limit does not stop the player from using networks that were shared with them: it only blocks the create button.");
        newConfig.save();
        GTLeisure.LOG
            .info("Migrated legacy wireless network limit {} from {} to {}", limit, legacy.getName(), target.getName());
    }

    /** Remaps the pre-split MessTech block/item names to the independent GTLeisure registrations. */
    public static void handleMissingMappings(FMLMissingMappingsEvent event) {
        if (event == null) return;

        for (MissingMapping mapping : event.getAll()) {
            if (mapping.getAction() != Action.DEFAULT) continue;

            if (isLegacyName(mapping.name, LEGACY_CORE_NAME, "wireless_network_core")) {
                if (mapping.type == GameRegistry.Type.BLOCK) {
                    mapping.remap(WirelessNetworkCoreBlock.INSTANCE);
                } else if (mapping.type == GameRegistry.Type.ITEM) {
                    Item item = Item.getItemFromBlock(WirelessNetworkCoreBlock.INSTANCE);
                    if (item != null) mapping.remap(item);
                    else mapping.warn();
                }
            } else if (mapping.type == GameRegistry.Type.ITEM
                && isLegacyName(mapping.name, LEGACY_TOOL_NAME, "wireless_network_binding_tool")) {
                    mapping.remap(WirelessNetworkBindingTool.INSTANCE);
                }
        }
    }

    private static boolean isLegacyName(String actual, String legacyCamel, String legacySnake) {
        if (actual == null) return false;
        String expectedCamel = LEGACY_MOD_ID + ":" + legacyCamel;
        String expectedSnake = LEGACY_MOD_ID + ":" + legacySnake;
        return actual.equalsIgnoreCase(expectedCamel) || actual.equalsIgnoreCase(expectedSnake);
    }
}
