package com.refinedmods.refinedstorage.legacy.power;

import static com.refinedmods.refinedstorage.legacy.power.DefaultEnergyUsage.*;

import java.util.HashMap;
import java.util.Map;

/** Resolve the server's RF/t settings once, using the category and key names from upstream ConfigImpl. */
final class PowerCosts {

    @FunctionalInterface
    interface Reader {

        long read(String category, String key, long fallback);
    }

    private final Map<String, Long> machines = new HashMap<>();
    private final Map<String, Long> upgrades = new HashMap<>();
    private final Map<String, Long> cards = new HashMap<>();
    final long driveDisk;
    final long interfaceDisk;
    final long pattern;
    final long relayOutput;

    PowerCosts(Reader settings) {
        machine(settings, "cable", CABLE);
        machine(settings, "importer", IMPORTER);
        machine(settings, "exporter", EXPORTER);
        machine(settings, "interface", INTERFACE);
        machine(settings, "external_storage", EXTERNAL_STORAGE);
        machine(settings, "exposer", EXPOSER);
        machine(settings, "detector", DETECTOR);
        machine(settings, "grid", GRID);
        machine(settings, "pattern_grid", PATTERN_GRID);
        machine(settings, "crafting_grid", CRAFTING_GRID);
        machine(settings, "disk_drive", DISK_DRIVE);
        machine(settings, "disk_interface", DISK_INTERFACE);
        machine(settings, "constructor", CONSTRUCTOR);
        machine(settings, "destructor", DESTRUCTOR);
        machine(settings, "storage_monitor", STORAGE_MONITOR);
        machine(settings, "network_receiver", NETWORK_RECEIVER);
        machine(settings, "network_transmitter", NETWORK_TRANSMITTER);
        machine(settings, "wireless_transmitter", WIRELESS_TRANSMITTER);
        machine(settings, "security_manager", SECURITY_MANAGER);
        machine(settings, "autocrafter", AUTOCRAFTER);
        machine(settings, "autocrafter_manager", AUTOCRAFTER_MANAGER);
        machine(settings, "autocrafting_monitor", AUTOCRAFTING_MONITOR);

        driveDisk = settings.read("diskdrive", "energyUsagePerDisk", DISK_DRIVE_PER_DISK);
        interfaceDisk = settings.read("diskinterface", "energyUsagePerDisk", DISK_INTERFACE_PER_DISK);
        pattern = settings.read("autocrafter", "energyUsagePerPattern", AUTOCRAFTER_PER_PATTERN);
        machines.put("relay", settings.read("relay", "inputNetworkEnergyUsage", RELAY_INPUT_NETWORK));
        relayOutput = settings.read("relay", "outputNetworkEnergyUsage", RELAY_OUTPUT_NETWORK);
        cards.put("security_card", settings.read("securitycard", "energyUsage", SECURITY_CARD));
        cards.put(
            "fallback_security_card",
            settings.read("fallbacksecuritycard", "energyUsage", FALLBACK_SECURITY_CARD));

        storage(settings, "1k", ONE_K_STORAGE_BLOCK, false);
        storage(settings, "4k", FOUR_K_STORAGE_BLOCK, false);
        storage(settings, "16k", SIXTEEN_K_STORAGE_BLOCK, false);
        storage(settings, "64k", SIXTY_FOUR_K_STORAGE_BLOCK, false);
        storage(settings, "creative", CREATIVE_STORAGE_BLOCK, false);
        storage(settings, "64b", SIXTY_FOUR_B_FLUID_STORAGE_BLOCK, true);
        storage(settings, "256b", TWO_HUNDRED_FIFTY_SIX_B_FLUID_STORAGE_BLOCK, true);
        storage(settings, "1024b", THOUSAND_TWENTY_FOUR_B_FLUID_STORAGE_BLOCK, true);
        storage(settings, "4096b", FOUR_THOUSAND_NINETY_SIX_B_FLUID_STORAGE_BLOCK, true);
        storage(settings, "creative", CREATIVE_FLUID_STORAGE_BLOCK, true);

        upgrades.put("speed_upgrade", settings.read("upgrade", "speedUpgradeEnergyUsage", SPEED_UPGRADE));
        upgrades.put("stack_upgrade", settings.read("upgrade", "stackUpgradeEnergyUsage", STACK_UPGRADE));
        upgrades.put("fortune_1_upgrade", settings.read("upgrade", "fortune1UpgradeEnergyUsage", FORTUNE_1_UPGRADE));
        upgrades.put("fortune_2_upgrade", settings.read("upgrade", "fortune2UpgradeEnergyUsage", FORTUNE_2_UPGRADE));
        upgrades.put("fortune_3_upgrade", settings.read("upgrade", "fortune3UpgradeEnergyUsage", FORTUNE_3_UPGRADE));
        upgrades.put("silk_touch_upgrade", settings.read("upgrade", "silkTouchUpgradeEnergyUsage", SILK_TOUCH_UPGRADE));
        upgrades.put("regulator_upgrade", settings.read("upgrade", "regulatorUpgradeEnergyUsage", REGULATOR_UPGRADE));
        upgrades.put("range_upgrade", settings.read("upgrade", "rangeUpgradeEnergyUsage", RANGE_UPGRADE));
        upgrades.put(
            "creative_range_upgrade",
            settings.read("upgrade", "creativeRangeUpgradeEnergyUsage", CREATIVE_RANGE_UPGRADE));
        upgrades
            .put("autocrafting_upgrade", settings.read("upgrade", "autocraftingUpgradeUsage", AUTOCRAFTING_UPGRADE));
    }

    private void machine(Reader settings, String id, long fallback) {
        machines.put(id, settings.read(id.replace("_", ""), "energyUsage", fallback));
    }

    private void storage(Reader settings, String tier, long fallback, boolean fluid) {
        String id = tier + (fluid ? "_fluid_storage_block" : "_storage_block");
        machines.put(id, settings.read(fluid ? "fluidstorageblock" : "storageblock", tier + "EnergyUsage", fallback));
    }

    long machine(String id) {
        return machines.getOrDefault(id, 0L);
    }

    long card(String id) {
        return cards.getOrDefault(id, 0L);
    }

    long upgrade(String id) {
        return upgrades.getOrDefault(id, 0L);
    }
}
