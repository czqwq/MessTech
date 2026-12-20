/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.regex.Pattern;

import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.oredict.OreDictionary;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.api.bus.device.Device;
import li.cil.oc2.api.bus.device.ItemDevice;
import li.cil.oc2.api.bus.device.provider.BlockDeviceProvider;
import li.cil.oc2.api.bus.device.provider.BlockDeviceQuery;
import li.cil.oc2.api.bus.device.provider.ItemDeviceProvider;
import li.cil.oc2.api.bus.device.provider.ItemDeviceQuery;
import li.cil.oc2.api.bus.device.vm.ArchitectureType;
import li.cil.oc2.device.world.WorldDevices;
import li.cil.oc2.rpc.RpcDevice;

/**
 * OC2 peripheral registration for Forge 1.7.10. Register once on both logical sides in the common
 * initialization handler. Each provider ID must be stable across versions and unique within its registry.
 */
public final class API {

    public static final String MOD_ID = "oc2";

    private static final Logger LOG = LogManager.getLogger(API.class);
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Map<String, BlockDeviceProvider> BLOCKS = new ConcurrentSkipListMap<>();
    private static final Map<String, ItemRegistration> ITEMS = new ConcurrentSkipListMap<>();

    private API() {}

    /** A provider may expose a new API on a block owned by any mod. Return Optional.empty() for other faces. */
    public static void registerBlockDeviceProvider(String id, BlockDeviceProvider provider) {
        register(BLOCKS, id, provider);
    }

    /** Register a computer card for every metadata value of an item. */
    public static void registerItemDeviceProvider(String id, Item item, ItemDeviceProvider provider) {
        registerItemDeviceProvider(id, item, OreDictionary.WILDCARD_VALUE, false, provider);
    }

    /**
     * Register a computer card or robot module. Slot selection uses only the item and metadata,
     * so inventory validation on the client never creates a world-bound device.
     *
     * @param metadata a stack damage value, or {@link OreDictionary#WILDCARD_VALUE}
     * @param robot    true for robot modules, false for computer cards
     */
    public static void registerItemDeviceProvider(String id, Item item, int metadata, boolean robot,
        ItemDeviceProvider provider) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(provider, "provider");
        register(ITEMS, id, new ItemRegistration(item, metadata, robot, provider));
    }

    private static <T> void register(Map<String, T> registry, String id, T provider) {
        if (id == null || !IDENTIFIER.matcher(id)
            .matches()) {
            throw new IllegalArgumentException("Expected a lowercase modid:path provider ID");
        }
        if (registry.putIfAbsent(id, Objects.requireNonNull(provider, "provider")) != null) {
            throw new IllegalArgumentException("Duplicate OC2 provider " + id);
        }
    }

    /** Internal hardware slot predicate. */
    public static boolean accepts(boolean robot, ItemStack stack) {
        if (stack == null || ITEMS.isEmpty()) return false;
        for (ItemRegistration registration : ITEMS.values()) {
            if (registration.matches(robot, stack)) return true;
        }
        return false;
    }

    /** Internal device-bus hook. Never perform a provider query on an unloaded or inaccessible face. */
    public static void addDevices(MachineHost host, int x, int y, int z, ForgeDirection side, UUID port,
        String[] aliases, List<RpcDevice> out) {
        if (BLOCKS.isEmpty() || !(host.world() instanceof WorldServer world)
            || world.isRemote
            || !world.blockExists(x, y, z)) return;
        BlockQuery query = new BlockQuery(
            host,
            world,
            x,
            y,
            z,
            side,
            world.getBlock(x, y, z),
            world.getTileEntity(x, y, z));
        for (Map.Entry<String, BlockDeviceProvider> entry : BLOCKS.entrySet()) {
            try {
                if (!query.canAccess()) return;
                Optional<Device> result = entry.getValue()
                    .getDevice(query);
                if (result.isPresent() && query.present()) {
                    UUID id = deviceId(port, "block", entry.getKey());
                    out.add(RpcDevice.external(id, result.get(), query::canAccess, aliases));
                }
            } catch (RuntimeException | LinkageError error) {
                LOG.warn("Skipping OC2 block device provider " + entry.getKey(), error);
            }
        }
    }

    /** Internal device-bus hook. Returns additional idle energy per running tick, saturated at Integer.MAX_VALUE. */
    public static int addItemDevices(MachineHost host, List<RpcDevice> out) {
        if (ITEMS.isEmpty()) return 0;
        long cost = 0;
        for (int slot = host.robot() ? 8 : 10; slot < host.hardware()
            .getSizeInventory(); slot++) {
            ItemStack stack = host.hardware()
                .getStackInSlot(slot);
            if (stack == null || stack.stackSize < 1) continue;
            ItemQuery query = new ItemQuery(host, slot, stack);
            for (Map.Entry<String, ItemRegistration> entry : ITEMS.entrySet()) {
                ItemRegistration registration = entry.getValue();
                if (!registration.matches(host.robot(), stack)) continue;
                try {
                    Optional<ItemDevice> result = registration.provider()
                        .getDevice(query);
                    if (!result.isPresent()) continue;
                    int extra = registration.provider()
                        .getEnergyConsumption(query);
                    if (extra < 0) throw new IllegalArgumentException("Negative OC2 peripheral energy cost");
                    if (!query.present(registration)) continue;
                    UUID id = deviceId(host.machineId(), "slot/" + slot, entry.getKey());
                    out.add(RpcDevice.external(id, result.get(), () -> query.present(registration)));
                    cost = Math.min(Integer.MAX_VALUE, cost + extra);
                } catch (RuntimeException | LinkageError error) {
                    LOG.warn("Skipping OC2 item device provider " + entry.getKey(), error);
                }
            }
        }
        return (int) cost;
    }

    static UUID deviceId(UUID owner, String location, String provider) {
        return UUID
            .nameUUIDFromBytes(("oc2/" + owner + "/" + location + "/" + provider).getBytes(StandardCharsets.UTF_8));
    }

    private static Optional<ArchitectureType> architecture(MachineHost host) {
        return switch (Content.id(
            host.hardware()
                .getStackInSlot(0))) {
            case "cpu_z80" -> Optional.of(ArchitectureType.Z80);
            case "cpu_riscv", "cpu_creative" -> Optional.of(ArchitectureType.RISCV);
            default -> Optional.empty();
        };
    }

    private record ItemRegistration(Item item, int metadata, boolean robot, ItemDeviceProvider provider) {

        boolean matches(boolean isRobot, ItemStack stack) {
            return robot == isRobot && stack.getItem() == item
                && (metadata == OreDictionary.WILDCARD_VALUE || metadata == stack.getItemDamage());
        }
    }

    private record ItemQuery(MachineHost host, int slot, ItemStack stack) implements ItemDeviceQuery {

        boolean present(ItemRegistration registration) {
            return stack.stackSize > 0 && host.hardware()
                .getStackInSlot(slot) == stack && registration.matches(host.robot(), stack);
        }

        @Override
        public Optional<ArchitectureType> getArchitectureType() {
            return architecture(host);
        }

        @Override
        public Optional<TileEntity> getContainerBlockEntity() {
            return host instanceof TileEntity tile ? Optional.of(tile) : Optional.empty();
        }

        @Override
        public Optional<Entity> getContainerEntity() {
            return host instanceof Entity entity ? Optional.of(entity) : Optional.empty();
        }

        @Override
        public ItemStack getItemStack() {
            return stack;
        }

        @Override
        public int getSlot() {
            return slot;
        }

        @Override
        public void markDirty() {
            if (host.hardware()
                .getStackInSlot(slot) == stack) host.changed();
        }
    }

    private record BlockQuery(MachineHost host, WorldServer world, int x, int y, int z, ForgeDirection side,
        Block block, TileEntity tile) implements BlockDeviceQuery {

        @Override
        public Optional<ArchitectureType> getArchitectureType() {
            return architecture(host);
        }

        @Override
        public WorldServer getLevel() {
            return world;
        }

        @Override
        public ChunkCoordinates getQueryPosition() {
            return new ChunkCoordinates(x, y, z);
        }

        @Override
        public ForgeDirection getQuerySide() {
            return side;
        }

        @Override
        public TileEntity getBlockEntity() {
            return tile;
        }

        boolean present() {
            return host.world() == world && world.blockExists(x, y, z)
                && world.getBlock(x, y, z) == block
                && world.getTileEntity(x, y, z) == tile
                && (tile == null || !tile.isInvalid());
        }

        @Override
        public boolean canAccess() {
            // A Forge protection listener may change or unload the target while handling the interaction.
            return present() && WorldDevices.canAccess(host, x, y, z, side) && present();
        }
    }
}
