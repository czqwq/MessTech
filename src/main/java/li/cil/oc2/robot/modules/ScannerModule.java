/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.material.MapColor;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.entity.monster.EntitySkeleton;
import net.minecraft.entity.monster.EntityZombie;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityOcelot;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityEgg;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenDesert;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.IFluidBlock;

import li.cil.oc2.device.vanilla.SpawnerDevice;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.rpc.RpcSide;
import li.cil.oc2.rpc.SystemDevice;

@IODeviceDescription(name = "SCANNR")
public final class ScannerModule extends RobotModule {

    private static final int RADIUS = 3;
    private static final int LENGTH = 2 * RADIUS + 1;
    private static final int LAYER = LENGTH * LENGTH;
    private static final int COOLDOWN = 5 * 20;
    private static final int MAX_ENTITIES = 20;
    private static final int OC_RANGE = 32;
    private static final int OC_VOLUME = 64;

    ScannerModule(RobotEntity robot, int slot) {
        super(robot, slot);
    }

    @RpcMethod(energy = 1)
    public Map<String, Object> inspect() {
        return inspect("front");
    }

    @RpcMethod(energy = 1, parameters = "side")
    public Map<String, Object> inspect(String side) {
        return inspectBlock(direction(side));
    }

    @RpcMethod(energy = 1, parameters = "side")
    public Map<String, Object> analyze(RpcSide side) {
        return analyze(side, Map.of());
    }

    @RpcMethod(energy = 1, parameters = { "side", "options" })
    public Map<String, Object> analyze(RpcSide side, Map<String, Object> options) {
        Geolyzer target = adjacent(side);
        // Keep ordinary OC2 inspect independent of add-on listeners, including when a scan is canceled.
        if (!Geolyzer.nativeAnalysis()) return inspectBlock(target.direction());
        Map<String, Object> result = target.analyze(options);
        server(); // An Analyze listener may have removed the module.
        return result;
    }

    @RpcMethod(energy = 1, parameters = { "side", "database", "slot" })
    public boolean store(RpcSide side, String database, int slot) {
        return adjacent(side).store(database, slot);
    }

    @RpcMethod(energy = 1)
    public Map<String, Object> scanUndergroundFluids() {
        return geolyzer(ForgeDirection.UNKNOWN).undergroundFluids();
    }

    private Geolyzer adjacent(RpcSide side) {
        if (side == null) throw new IllegalArgumentException("missing side");
        return geolyzer(side.toGlobal(robot.facing()));
    }

    private Geolyzer geolyzer(ForgeDirection direction) {
        Geolyzer target = Geolyzer.at(robot, server(), direction);
        server(); // Recheck the installed stack after Forge protection listeners run.
        return target;
    }

    private Map<String, Object> inspectBlock(ForgeDirection dir) {
        World world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        Map<String, Object> result = new LinkedHashMap<>();
        boolean loaded = world.blockExists(x, y, z);
        boolean air = !loaded || world.isAirBlock(x, y, z);
        Block block = air ? Blocks.air : world.getBlock(x, y, z);
        int meta = air ? 0 : world.getBlockMetadata(x, y, z);
        String name = Block.blockRegistry.getNameForObject(block);
        if (!air) result.put("block", name);
        Fluid fluid = fluid(block);
        if (fluid != null) result.put("fluid", SystemDevice.fluidName(fluid));
        result.put("entities", loaded ? entities(x, y, z, 0) : new String[0]);

        // OC1 geolyzer.analyze uses these names and the original metadata value. Never export tile NBT.
        result.put("name", name);
        result.put("metadata", meta);
        result.put("hardness", air ? 0f : hardness(world, x, y, z, block));
        result.put("harvestLevel", block.getHarvestLevel(meta));
        String tool = block.getHarvestTool(meta);
        if (tool != null) result.put("harvestTool", tool);
        MapColor color = block.getMapColor(meta);
        if (color != null) result.put("color", color.colorValue);
        if (block instanceof BlockCrops || block == Blocks.melon_stem || block == Blocks.pumpkin_stem) {
            result.put("growth", Math.min(1f, meta / 7f));
        } else if (block == Blocks.cocoa) {
            result.put("growth", Math.min(1f, (meta >> 2) / 2f));
        } else if (block == Blocks.nether_wart) {
            result.put("growth", Math.min(1f, meta / 3f));
        } else if (block == Blocks.melon_block || block == Blocks.pumpkin
            || block == Blocks.cactus
            || block == Blocks.reeds) {
                result.put("growth", 1f);
            }
        return result;
    }

    @RpcMethod(energy = 10)
    public Map<String, Object> scan() {
        byte[] hardness = scanCube();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("hardness", hardness);
        result.put("entities", entities(robot.x(), robot.y(), robot.z(), RADIUS));
        return result;
    }

    private void beginScan() {
        long now = server().getTotalWorldTime();
        long remaining = data().getLong("ready_at") - now;
        if (remaining > 0 && remaining <= COOLDOWN) throw new IllegalStateException("scanner is recharging");
        data().setLong("ready_at", now + COOLDOWN);
        robot.changed();
    }

    private byte[] scanCube() {
        beginScan();
        World world = server();
        byte[] values = new byte[LAYER * LENGTH];
        int i = 0;
        for (int dy = -RADIUS; dy <= RADIUS; dy++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                    values[i++] = (byte) encoded(world, robot.x() + dx, robot.y() + dy, robot.z() + dz);
                }
            }
        }
        data().setByteArray("last_scan", values.clone());
        return values;
    }

    /** OC1 geolyzer supports a column or a small cuboid, in x,z,y order. Share the OC2 scan cooldown. */
    @RpcMethod(energy = 10, parameters = { "x", "z", "y", "width", "depth", "height", "ignoreReplaceable" })
    public double[] scanArea(int x, int z, int y, int width, int depth, int height, boolean ignoreReplaceable) {
        if (!validExtent(x, width) || !validExtent(y, height) || !validExtent(z, depth)) {
            throw new IllegalArgumentException("location out of bounds");
        }
        if (width * depth * height > OC_VOLUME) throw new IllegalArgumentException("volume too large (maximum is 64)");
        beginScan();
        World world = server();
        double[] values = new double[OC_VOLUME];
        int index = 0;
        for (int dy = y; dy < y + height; dy++) {
            for (int dz = z; dz < z + depth; dz++) {
                for (int dx = x; dx < x + width; dx++) {
                    int px = robot.x() + dx;
                    int py = robot.y() + dy;
                    int pz = robot.z() + dz;
                    int i = index++;
                    if (!world.blockExists(px, py, pz) || world.isAirBlock(px, py, pz)) continue;
                    Block block = world.getBlock(px, py, pz);
                    if (ignoreReplaceable && fluid(block) == null && block.isReplaceable(world, px, py, pz)) continue;
                    // Match the default OC1 distance-dependent noise without advancing the world's RNG.
                    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    double noise = ThreadLocalRandom.current()
                        .nextInt(-128, 128) / 128d
                        / 33d;
                    values[i] = hardness(world, px, py, pz, block) + noise * distance * 2;
                }
            }
        }
        return values;
    }

    private static boolean validExtent(int start, int count) {
        return start >= -OC_RANGE && start <= OC_RANGE && count >= 1 && count <= OC_RANGE - start + 1;
    }

    @RpcMethod
    public boolean canSeeSky() {
        World world = server();
        return !world.provider.hasNoSky && world.blockExists(robot.x(), robot.y(), robot.z())
            && world.canBlockSeeTheSky(robot.x(), robot.y(), robot.z());
    }

    @RpcMethod
    public boolean isSunVisible() {
        World world = server();
        return world.isDaytime() && canSeeSky()
            && ((!world.isRaining() && !world.isThundering())
                || world.getBiomeGenForCoords(robot.x(), robot.z()) instanceof BiomeGenDesert);
    }

    @IOCallback(value = 1, energy = 1)
    public void inspect(IOInputStream args, IOOutputStream out) throws IOException {
        ForgeDirection dir = direction(side(args.readU8()));
        World world = server();
        int x = robot.x() + dir.offsetX;
        int y = robot.y() + dir.offsetY;
        int z = robot.z() + dir.offsetZ;
        boolean loaded = world.blockExists(x, y, z);
        Block block = !loaded || world.isAirBlock(x, y, z) ? Blocks.air : world.getBlock(x, y, z);
        Fluid fluid = fluid(block);
        int blockId = Block.getIdFromBlock(block);
        int fluidId = fluid == null ? 0 : FluidRegistry.getFluidID(fluid);
        if ((blockId | fluidId) >>> 16 != 0) throw new IllegalStateException("registry id exceeds 16 bits");
        out.writeU16(blockId);
        out.writeU16(fluidId);
        out.writeU8(loaded ? entities(x, y, z, 0).length : 0);
    }

    @IOCallback(value = 2, energy = 10)
    public void scan(IOOutputStream out) throws IOException {
        scanCube();
        out.writeU8(entities(robot.x(), robot.y(), robot.z(), RADIUS).length);
    }

    @IOCallback(3)
    public void getScanLayer(IOInputStream args, IOOutputStream out) throws IOException {
        int layer = args.readU8();
        if (layer >= LENGTH) throw new IllegalArgumentException("invalid scan layer");
        NBTTagCompound state = data();
        byte[] values = state.getByteArray("last_scan");
        if (values.length != LAYER * LENGTH) throw new IllegalStateException("no scan yet");
        out.write(values, layer * LAYER, LAYER);
    }

    @IOCallback(4)
    public void canSeeSky(IOOutputStream out) throws IOException {
        out.writeU8(canSeeSky() ? 1 : 0);
    }

    private String[] entities(int x, int y, int z, int radius) {
        AxisAlignedBB bounds = AxisAlignedBB
            .getBoundingBox(x - radius, y - radius, z - radius, x + radius + 1, y + radius + 1, z + radius + 1);
        List<Entity> results = server().getEntitiesWithinAABBExcludingEntity(robot, bounds);
        return results.stream()
            .filter(entity -> !entity.isDead)
            .sorted(Comparator.comparingDouble(robot::getDistanceSqToEntity))
            .limit(MAX_ENTITIES)
            .map(ScannerModule::name)
            .toArray(String[]::new);
    }

    static String name(Entity entity) {
        if (entity instanceof EntityPlayer) return "minecraft:player";
        if (entity instanceof RobotEntity) return "oc2:robot";
        String raw = EntityList.getEntityString(entity);
        if (raw == null) {
            // These have no save ID in vanilla 1.7.10.
            if (entity instanceof EntityEgg) return "minecraft:egg";
            if (entity instanceof EntityFishHook) return "minecraft:fishing_bobber";
            if (entity instanceof EntityLightningBolt) return "minecraft:lightning_bolt";
            return "unknown";
        }
        int variant = switch (raw) {
            case "Skeleton" -> entity instanceof EntitySkeleton skeleton ? skeleton.getSkeletonType() : 0;
            case "Zombie" -> entity instanceof EntityZombie zombie && zombie.isVillager() ? 1 : 0;
            case "EntityHorse" -> entity instanceof EntityHorse horse ? horse.getHorseType() : 0;
            case "Ozelot" -> entity instanceof EntityOcelot cat ? cat.getTameSkin() : 0;
            default -> 0;
        };
        return entityName(raw, variant);
    }

    static String entityName(String raw, int variant) {
        if (raw.indexOf(':') >= 0) return raw;
        // FML uses modid.entityName. Keep the mod's spelling, including any dots inside the path.
        int separator = raw.indexOf('.');
        if (separator > 0) return raw.substring(0, separator) + ":" + raw.substring(separator + 1);
        return SpawnerDevice.entityName(raw, variant);
    }

    private static Fluid fluid(Block block) {
        if (block == Blocks.water || block == Blocks.flowing_water) return FluidRegistry.WATER;
        if (block == Blocks.lava || block == Blocks.flowing_lava) return FluidRegistry.LAVA;
        if (block instanceof IFluidBlock liquid) return liquid.getFluid();
        return FluidRegistry.lookupFluidForBlock(block);
    }

    private static float hardness(World world, int x, int y, int z, Block block) {
        float value = block.getBlockHardness(world, x, y, z);
        return Float.isFinite(value) ? value : -1;
    }

    private static int encoded(World world, int x, int y, int z) {
        if (!world.blockExists(x, y, z)) return 255;
        if (world.isAirBlock(x, y, z)) return 0;
        Block block = world.getBlock(x, y, z);
        if (block.getMaterial()
            .isLiquid() || block instanceof IFluidBlock) return 254;
        float value = hardness(world, x, y, z, block);
        return value < 0 ? 255 : Math.max(1, Math.min(253, Math.round(value * 10)));
    }
}
