/* SPDX-License-Identifier: MIT */

package li.cil.oc2;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import net.minecraftforge.common.config.Configuration;

/** World and device settings are fixed at startup. All sizes are in bytes. */
public final class Config {

    private static final int MIB = 1024 * 1024;
    public static final int MEDIA_SIZE_LIMIT = 256 * MIB;
    public static final int MAX_MEMORY_BANK_SIZE = 256 * MIB;
    public static long maxAllocatedMemory = 2048L * MIB;
    public static UUID fakePlayerUUID = UUID.fromString("e39dd9a7-514f-4a2d-aa5e-b6030621416d");
    public static boolean useEnergy = true;
    public static boolean ownerOnly = true;
    public static boolean allowOCComponents = true;
    public static boolean allowOCControl;
    public static boolean allowOCFrames;
    public static boolean internetEnabled;
    public static List<String> internetAllowedHosts = Collections.emptyList();

    public static int workerCount = 0;
    public static int riscvCycleBudgetPerSecond = 25_000_000;
    public static int z80CycleBudgetPerSecond = 4_000_000;
    public static int terminalScrollbackLines = 1000;

    public static int maxBlobCount = 1024;
    public static int maxTrashedBlobCount = 64;
    public static int blobEvictionGraceHours = 168;
    public static int maxBlobCapacity = 16 * MIB;

    public static int memorySmallSize = 2 * MIB;
    public static int memoryMediumSize = 4 * MIB;
    public static int memoryLargeSize = 8 * MIB;
    public static int hardDriveSmallSize = 2 * MIB;
    public static int hardDriveMediumSize = 4 * MIB;
    public static int hardDriveLargeSize = 8 * MIB;
    public static int floppySize = 512 * 1024;

    public static double busCableEnergyPerTick = 0.1;
    public static double busInterfaceEnergyPerTick = 0.5;
    public static int computerEnergyStorage = 2000;
    public static int chargerEnergyPerTick = 2500;
    public static int chargerEnergyStorage = 10000;
    public static int projectorEnergyPerTick = 20;
    public static int projectorEnergyStorage = 2000;
    public static int internetGatewayEnergyPerPacket = 20;
    public static int internetGatewayEnergyStorage = 2000;

    public static double robotCpuEnergyMultiplier = 0.5;
    public static int robotEnergyStorage = 750000;

    public static int riscvCpuEnergyPerTick = 10;
    public static int z80CpuEnergyPerTick = 2;
    public static double memoryEnergyPerMegabytePerTick = 0.5;
    public static double hardDriveEnergyPerMegabytePerTick = 1.0;
    public static int redstoneInterfaceCardEnergyPerTick = 1;
    public static int serialInterfaceCardEnergyPerTick = 1;
    public static int networkInterfaceEnergyPerTick = 2;
    public static int networkTunnelEnergyPerTick = 3;
    public static int fileImportExportCardEnergyPerTick = 1;
    public static int soundCardEnergyPerTick = 1;
    public static int blockOperationsModuleEnergyPerTick = 2;

    public static int projectorAverageMaxBytesPerSecond = 160 * 1024;
    public static int soundCardAverageMaxBytesPerSecond = 96 * 1024;
    public static int ethernetFrameTimeToLive = 12;
    public static int hubEthernetFramesPerTick = 32;

    public static int internetSessionsTotal = 128;
    public static int internetBytesPerSecond = 64 * 1024;
    public static int internetBytesPerSecondTotal = 512 * 1024;

    private Config() {}

    static void load(File path) {
        Configuration cfg = new Configuration(path);
        cfg.load();
        maxAllocatedMemory = (long) MIB * cfg.getInt(
            "memoryLimitMiB",
            "vm",
            2048,
            1,
            1_048_576,
            "Maximum combined memory allocation for virtual machines in MiB.");
        String id = cfg.getString(
            "fakePlayerUUID",
            "admin",
            fakePlayerUUID.toString(),
            "Fallback identity for machines without an owner.");
        try {
            fakePlayerUUID = UUID.fromString(id);
        } catch (IllegalArgumentException ex) {
            OC2.LOG.warn("Invalid fakePlayerUUID in oc2.cfg, using {}", fakePlayerUUID);
        }
        ownerOnly = cfg.getBoolean(
            "ownerOnly",
            "admin",
            true,
            "Restrict access to placed devices and robots to their owners and administrators. "
                + "Block anonymous inventory automation for computer hardware and removable drives.");
        useEnergy = cfg.getBoolean("useEnergy", "energy", true, "Draw power from attached sources.");
        allowOCComponents = cfg.getBoolean(
            "allowOCComponents",
            "opencomputers",
            true,
            "Allow a connected case to use visible OpenComputers components and registered block drivers.");
        allowOCControl = cfg.getBoolean(
            "allowOCControl",
            "opencomputers",
            false,
            "Let connected OpenComputers computers control the case power.");
        allowOCFrames = cfg.getBoolean(
            "allowOCFrames",
            "opencomputers",
            false,
            "Exchange Ethernet frames with OpenComputers using the wired modem bridge.");
        internetEnabled = cfg.getBoolean(
            "internetEnabled",
            "admin.internet",
            false,
            "Allow outbound gateway traffic to explicitly permitted public addresses. Traffic uses this server's address.");
        internetAllowedHosts = Collections.unmodifiableList(
            Arrays.asList(
                cfg.getStringList(
                    "internetAllowedHosts",
                    "admin.internet",
                    new String[0],
                    "Exact public IPv4 addresses reachable through the gateway. Empty disables all outbound connections.")));

        workerCount = cfg.getInt(
            "workerCount",
            "vm",
            workerCount,
            0,
            128,
            "Worker threads for all machines. Zero selects automatically.");
        riscvCycleBudgetPerSecond = cfg.getInt(
            "riscvCycleBudgetPerSecond",
            "vm",
            riscvCycleBudgetPerSecond,
            20,
            1000000000,
            "RISC-V clock in cycles per second.");
        z80CycleBudgetPerSecond = cfg.getInt(
            "z80CycleBudgetPerSecond",
            "vm",
            z80CycleBudgetPerSecond,
            20,
            1000000000,
            "Z80 clock in cycles per second.");
        terminalScrollbackLines = cfg.getInt(
            "terminalScrollbackLines",
            "vm",
            terminalScrollbackLines,
            0,
            4000,
            "Scrollback lines kept in memory per terminal. The screen and recent history saved in chunk NBT are limited to 64 KiB.");

        maxBlobCount = cfg.getInt(
            "maxBlobCount",
            "admin.storage",
            maxBlobCount,
            0,
            1000000,
            "Maximum files per world, applied separately to media and VM snapshots. Zero disables the limit.");
        maxTrashedBlobCount = cfg.getInt(
            "maxTrashedBlobCount",
            "admin.storage",
            maxTrashedBlobCount,
            0,
            1000000,
            "Retired media retained in the recovery directory.");
        blobEvictionGraceHours = cfg.getInt(
            "blobEvictionGraceHours",
            "admin.storage",
            blobEvictionGraceHours,
            0,
            876000,
            "Grace period in hours before old retired media may be removed.");
        maxBlobCapacity = cfg.getInt(
            "maxBlobCapacity",
            "admin.storage",
            maxBlobCapacity,
            0,
            MEDIA_SIZE_LIMIT,
            "Per-medium byte quota. Set to 0 to use only the 256 MiB implementation limit.");
        if (maxBlobCapacity > 0) maxBlobCapacity = Math.max(8192, maxBlobCapacity);
        final int mediumLimit = maxBlobCapacity > 0 ? maxBlobCapacity : MEDIA_SIZE_LIMIT;

        memorySmallSize = cfg.getInt(
            "memorySmallSize",
            "vm.sizes",
            memorySmallSize,
            4096,
            MAX_MEMORY_BANK_SIZE,
            "Capacity in bytes, rounded down to a multiple of four.") & ~3;
        memoryMediumSize = cfg.getInt(
            "memoryMediumSize",
            "vm.sizes",
            memoryMediumSize,
            4096,
            MAX_MEMORY_BANK_SIZE,
            "Capacity in bytes, rounded down to a multiple of four.") & ~3;
        memoryLargeSize = cfg.getInt(
            "memoryLargeSize",
            "vm.sizes",
            memoryLargeSize,
            4096,
            MAX_MEMORY_BANK_SIZE,
            "Capacity in bytes, rounded down to a multiple of four.") & ~3;
        hardDriveSmallSize = cfg
            .getInt("hardDriveSmallSize", "vm.sizes", hardDriveSmallSize, 4096, mediumLimit, "Capacity in bytes.");
        hardDriveMediumSize = cfg
            .getInt("hardDriveMediumSize", "vm.sizes", hardDriveMediumSize, 4096, mediumLimit, "Capacity in bytes.");
        hardDriveLargeSize = cfg
            .getInt("hardDriveLargeSize", "vm.sizes", hardDriveLargeSize, 4096, mediumLimit, "Capacity in bytes.");
        floppySize = cfg
            .getInt("floppySize", "vm.sizes", floppySize, 4096, mediumLimit, "Floppy disk capacity in bytes.");

        busCableEnergyPerTick = decimal(
            cfg,
            "busCableEnergyPerTick",
            "energy.blocks",
            busCableEnergyPerTick,
            "Energy use in RF per tick.");
        busInterfaceEnergyPerTick = decimal(
            cfg,
            "busInterfaceEnergyPerTick",
            "energy.blocks",
            busInterfaceEnergyPerTick,
            "Energy use in RF per tick.");
        computerEnergyStorage = cfg.getInt(
            "computerEnergyStorage",
            "energy.blocks",
            computerEnergyStorage,
            0,
            1000000000,
            "RF capacity. Set to zero to disable the energy requirement.");
        chargerEnergyPerTick = cfg.getInt(
            "chargerEnergyPerTick",
            "energy.blocks",
            chargerEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        chargerEnergyStorage = cfg.getInt(
            "chargerEnergyStorage",
            "energy.blocks",
            chargerEnergyStorage,
            0,
            1000000000,
            "RF capacity. Set to zero to disable the energy requirement.");
        projectorEnergyPerTick = cfg.getInt(
            "projectorEnergyPerTick",
            "energy.blocks",
            projectorEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        projectorEnergyStorage = cfg.getInt(
            "projectorEnergyStorage",
            "energy.blocks",
            projectorEnergyStorage,
            0,
            1000000000,
            "RF capacity. Set to zero to disable the energy requirement.");
        internetGatewayEnergyPerPacket = cfg.getInt(
            "internetGatewayEnergyPerPacket",
            "energy.blocks",
            internetGatewayEnergyPerPacket,
            0,
            1000000000,
            "RF per packet.");
        internetGatewayEnergyStorage = cfg.getInt(
            "internetGatewayEnergyStorage",
            "energy.blocks",
            internetGatewayEnergyStorage,
            0,
            1000000000,
            "RF capacity. Set to zero to disable the energy requirement.");

        robotCpuEnergyMultiplier = decimal(
            cfg,
            "robotCpuEnergyMultiplier",
            "energy.entities",
            robotCpuEnergyMultiplier,
            "Scale CPU energy use on robots.");
        robotEnergyStorage = cfg.getInt(
            "robotEnergyStorage",
            "energy.entities",
            robotEnergyStorage,
            0,
            1000000000,
            "RF capacity. Set to zero to disable the energy requirement.");

        riscvCpuEnergyPerTick = cfg.getInt(
            "riscvCpuEnergyPerTick",
            "energy.items",
            riscvCpuEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        z80CpuEnergyPerTick = cfg.getInt(
            "z80CpuEnergyPerTick",
            "energy.items",
            z80CpuEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        memoryEnergyPerMegabytePerTick = decimal(
            cfg,
            "memoryEnergyPerMegabytePerTick",
            "energy.items",
            memoryEnergyPerMegabytePerTick,
            "Energy use in RF per tick.");
        hardDriveEnergyPerMegabytePerTick = decimal(
            cfg,
            "hardDriveEnergyPerMegabytePerTick",
            "energy.items",
            hardDriveEnergyPerMegabytePerTick,
            "Energy use in RF per tick.");
        redstoneInterfaceCardEnergyPerTick = cfg.getInt(
            "redstoneInterfaceCardEnergyPerTick",
            "energy.items",
            redstoneInterfaceCardEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        serialInterfaceCardEnergyPerTick = cfg.getInt(
            "serialInterfaceCardEnergyPerTick",
            "energy.items",
            serialInterfaceCardEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        networkInterfaceEnergyPerTick = cfg.getInt(
            "networkInterfaceEnergyPerTick",
            "energy.items",
            networkInterfaceEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        networkTunnelEnergyPerTick = cfg.getInt(
            "networkTunnelEnergyPerTick",
            "energy.items",
            networkTunnelEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        fileImportExportCardEnergyPerTick = cfg.getInt(
            "fileImportExportCardEnergyPerTick",
            "energy.items",
            fileImportExportCardEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        soundCardEnergyPerTick = cfg.getInt(
            "soundCardEnergyPerTick",
            "energy.items",
            soundCardEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");
        blockOperationsModuleEnergyPerTick = cfg.getInt(
            "blockOperationsModuleEnergyPerTick",
            "energy.items",
            blockOperationsModuleEnergyPerTick,
            0,
            1000000000,
            "Energy use in RF per tick.");

        projectorAverageMaxBytesPerSecond = cfg.getInt(
            "projectorAverageMaxBytesPerSecond",
            "admin.network",
            projectorAverageMaxBytesPerSecond,
            0,
            16777216,
            "Shared projector bandwidth in bytes per second.");
        soundCardAverageMaxBytesPerSecond = cfg.getInt(
            "soundCardAverageMaxBytesPerSecond",
            "admin.network",
            soundCardAverageMaxBytesPerSecond,
            0,
            16777216,
            "Shared sound bandwidth in bytes per second.");
        ethernetFrameTimeToLive = cfg.getInt(
            "ethernetFrameTimeToLive",
            "admin.network",
            ethernetFrameTimeToLive,
            1,
            64,
            "Maximum hops of an in-game Ethernet frame.");
        hubEthernetFramesPerTick = cfg.getInt(
            "hubEthernetFramesPerTick",
            "admin.network",
            hubEthernetFramesPerTick,
            1,
            1024,
            "Maximum number of frames forwarded by a hub per tick.");

        internetSessionsTotal = cfg.getInt(
            "internetSessionsTotal",
            "admin.internet",
            internetSessionsTotal,
            1,
            4096,
            "Maximum outbound connections on this server.");
        internetBytesPerSecond = cfg.getInt(
            "internetBytesPerSecond",
            "admin.internet",
            internetBytesPerSecond,
            30280,
            16777216,
            "Per-gateway throughput limit.");
        internetBytesPerSecondTotal = cfg.getInt(
            "internetBytesPerSecondTotal",
            "admin.internet",
            internetBytesPerSecondTotal,
            30280,
            134217728,
            "Total gateway throughput limit.");

        if (cfg.hasChanged()) cfg.save();
    }

    private static double decimal(Configuration cfg, String key, String category, double fallback, String description) {
        double value = cfg.get(category, key, fallback, description, 0D, 1_000_000D)
            .getDouble(fallback);
        return Double.isFinite(value) ? Math.min(1_000_000D, Math.max(0, value)) : fallback;
    }

    public static boolean computersUseEnergy() {
        return useEnergy && computerEnergyStorage > 0;
    }

    public static boolean robotsUseEnergy() {
        return useEnergy && robotEnergyStorage > 0;
    }

    public static boolean chargersUseEnergy() {
        return useEnergy && chargerEnergyStorage > 0 && chargerEnergyPerTick > 0;
    }

    public static boolean projectorsUseEnergy() {
        return useEnergy && projectorEnergyStorage > 0 && projectorEnergyPerTick > 0;
    }

    public static boolean internetGatewaysUseEnergy() {
        return useEnergy && internetGatewayEnergyStorage > 0 && internetGatewayEnergyPerPacket > 0;
    }
}
