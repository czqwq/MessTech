/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;
import ic2.api.crops.ICropTile;
import li.cil.oc.Settings;
import li.cil.oc.api.event.GeolyzerEvent;
import li.cil.oc.api.network.EnvironmentHost;
import li.cil.oc2.Config;
import li.cil.oc2.MachineHost;
import li.cil.oc2.device.world.WorldDevices;

/** One server-side OC1 scanner operation. No world reference is retained between calls. */
record Geolyzer(MachineHost robot, World world, ForgeDirection direction, int x, int y, int z) {

    private static final List<String> TEXT = List
        .of("name", "harvestTool", "facing", "machineType", "metaId", "crop:name");
    private static final List<String> NUMBERS = List.of(
        "id",
        "metadata",
        "hardness",
        "harvestLevel",
        "color",
        "growth",
        "gtMetaId",
        "gain",
        "maxGain",
        "maxGrowth",
        "strength",
        "maxStrength",
        "crop:tier",
        "crop:size",
        "crop:maxSize",
        "crop:growth",
        "crop:gain",
        "crop:resistance",
        "crop:fertilizer",
        "crop:hydration",
        "crop:weedex",
        "crop:humidity",
        "crop:nutrients",
        "crop:air",
        "crop:roots");

    static Geolyzer at(MachineHost robot, World world, ForgeDirection direction) {
        int x = robot.x() + direction.offsetX;
        int y = robot.y() + direction.offsetY;
        int z = robot.z() + direction.offsetZ;
        Geolyzer target = new Geolyzer(robot, world, direction, x, y, z);
        // A deposit scan samples the robot's own position. All other queries touch the opposite block face.
        ForgeDirection face = direction == ForgeDirection.UNKNOWN ? ForgeDirection.UP : direction.getOpposite();
        if (!target.present() || !WorldDevices.canAccess(robot, x, y, z, face) || !target.present()) {
            throw new IllegalArgumentException("target is unloaded or protected");
        }
        return target;
    }

    private boolean present() {
        return robot.world() == world && !world.isRemote
            && world.blockExists(x, y, z)
            && robot.x() + direction.offsetX == x
            && robot.y() + direction.offsetY == y
            && robot.z() + direction.offsetZ == z;
    }

    static boolean nativeAnalysis() {
        return Config.allowOCComponents && Loader.isModLoaded("OpenComputers");
    }

    Map<String, Object> analyze(Map<String, Object> options) {
        Block block = world.getBlock(x, y, z);
        int metadata = world.getBlockMetadata(x, y, z);
        TileEntity tile = world.getTileEntity(x, y, z);
        Map<String, Object> result;
        try {
            if (!NativeHost.enabled()) throw new IllegalStateException("not enabled in config");
            // OC's IC2 listener unconditionally sets scan level 4. Never let a query identify an unknown crop.
            if (Loader.isModLoaded("IC2")) IndustrialCraft.check(this, tile);
            result = new NativeHost(robot).post(this, options);
        } catch (LinkageError unavailable) {
            throw new IllegalStateException("geolyzer integration unavailable", unavailable);
        }
        if (result == null) throw new IllegalStateException("scan was canceled");
        if (!present() || world.getBlock(x, y, z) != block
            || world.getBlockMetadata(x, y, z) != metadata
            || world.getTileEntity(x, y, z) != tile
            || tile != null && tile.isInvalid()) {
            throw new IllegalStateException("scan target changed");
        }
        return result;
    }

    boolean store(String database, int slot) {
        Block block = world.getBlock(x, y, z);
        Item item = Item.getItemFromBlock(block);
        if (item == null) throw new IllegalArgumentException("block has no registered item representation");
        // Match OC's block and damage only. Pick-block and actual drops can carry private inventory or device NBT.
        int metadata = world.getBlockMetadata(x, y, z);
        ItemStack stack = new ItemStack(item, 1, block.damageDropped(metadata));
        stack.setTagCompound(null);
        if (!present() || world.getBlock(x, y, z) != block || world.getBlockMetadata(x, y, z) != metadata) {
            throw new IllegalStateException("scan target changed");
        }
        return WorldDevices.store(robot, stack, database, slot);
    }

    Map<String, Object> undergroundFluids() {
        ModContainer gt = Loader.isModLoaded("gregtech") ? Loader.instance()
            .getIndexedModList()
            .get("gregtech") : null;
        if (gt == null || !supportedGT(gt.getVersion()))
            throw new IllegalStateException("underground scan unavailable");
        Map<String, Object> result;
        try {
            result = UndergroundFluids.read(world, x >> 4, z >> 4);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Never fall back to the GT drain API. Its read mode can still zero a depleted deposit.
            throw new IllegalStateException("underground scan unavailable", unavailable);
        }
        if (result == null) throw new IllegalStateException("no underground fluid");
        return result;
    }

    static boolean supportedGT(String version) {
        return "5.09.54.264".equals(version) || "5.09.54.265".equals(version);
    }

    /** Only the documented scalar fields and GT text array may cross RPC, never a TE, NBT or arbitrary object. */
    static Map<String, Object> publicData(Map<String, Object> data) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : TEXT) {
            if (data.get(key) instanceof String value && value.length() <= 1024) result.put(key, value);
        }
        for (String key : NUMBERS) {
            Object value = data.get(key);
            if (value instanceof Integer || value instanceof Long
                || value instanceof Short
                || value instanceof Byte
                || value instanceof Float f && Float.isFinite(f)
                || value instanceof Double d && Double.isFinite(d)) {
                result.put(key, value);
            }
        }
        if (data.get("sensorInformation") instanceof String[]lines && lines.length <= 256) {
            int remaining = 16384;
            for (String line : lines) {
                if (line != null && (remaining -= line.length()) < 0) return result;
            }
            result.put("sensorInformation", lines.clone());
        }
        return result;
    }

    private static final class IndustrialCraft {

        static void check(Geolyzer target, TileEntity tile) {
            if (!(tile instanceof ICropTile crop)) return;
            int scanLevel;
            try {
                scanLevel = crop.getScanLevel();
            } catch (RuntimeException failure) {
                throw new IllegalStateException("geolyzer analysis failed", failure);
            }
            if (scanLevel != 4) throw new IllegalArgumentException("crop has not been fully analyzed");
            // TileEntityCrop may compute its air quality by reading every neighbor in a 3x3 square.
            int x = target.x, y = target.y, z = target.z;
            if (!target.world.checkChunksExist(x - 1, y, z - 1, x + 1, y, z + 1)) {
                throw new IllegalStateException("crop surroundings unloaded");
            }
        }
    }

    private record NativeHost(MachineHost host) implements EnvironmentHost {

        static boolean enabled() {
            return Settings.get()
                .allowItemStackInspection();
        }

        Map<String, Object> post(Geolyzer target, Map<String, Object> options) {
            try {
                GeolyzerEvent.Analyze event = new GeolyzerEvent.Analyze(
                    this,
                    options == null ? Map.of() : options,
                    target.x,
                    target.y,
                    target.z);
                if (MinecraftForge.EVENT_BUS.post(event) || event.isCanceled()) return null;
                return publicData(event.data);
            } catch (RuntimeException failure) {
                // Add-ons can include server data in an exception message. Fail the query without retrying it.
                throw new IllegalStateException("geolyzer analysis failed", failure);
            }
        }

        @Override
        public World world() {
            return host.world();
        }

        @Override
        public double xPosition() {
            return host.x() + 0.5;
        }

        @Override
        public double yPosition() {
            return host.y() + 0.5;
        }

        @Override
        public double zPosition() {
            return host.z() + 0.5;
        }

        @Override
        public void markChanged() {
            host.changed();
        }
    }
}
