package com.refinedmods.refinedstorage.legacy.external;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.IFluidHandler;

import com.colossalchest2.CoreTile;
import com.colossalchest2.PortTile;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.api.resource.ResourceCount;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.Storage;
import com.refinedmods.refinedstorage.api.storage.external.ExternalStorageProvider;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.automation.RSInterfaceNode;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/**
 * One server-side connection to a loaded Forge tile. Both automation and external storage use the same
 * implementation. Only a mounted provider participates in network filtering, ordering and excess voiding.
 */
final class ForgeStorage implements Storage, ExternalStorageProvider {

    // An inventory can forward requests back to another RS connection via pipes, interfaces or another mod.
    private static final Set<TileEntity> VISITING = Collections.newSetFromMap(new IdentityHashMap<>());

    final RSNode node;
    final RSNetwork network;
    final TileEntity primary;
    private final TileEntity target;
    private final TileEntity other;
    private final ForgeDirection side;
    private final IInventory inventory;
    private final FluidAccess fluids;
    long itemCount;
    long fluidCount;

    static ForgeStorage resolve(RSNode node, RSNetwork network) {
        if (node == null || node.isInvalid()
            || node.getWorldObj() == null
            || node.getWorldObj().isRemote
            || node.direction() == ForgeDirection.UNKNOWN) return null;
        TileEntity target = node.target();
        if (target == null || target.isInvalid()
            || !(target instanceof IInventory || target instanceof IFluidHandler)
            || !accessible(node, target)) return null;
        CoreTile core = target instanceof PortTile port ? port.core() : null;
        if (target instanceof PortTile && (core == null || !core.isFormed())) return null;
        return new ForgeStorage(node, network, target, core);
    }

    private ForgeStorage(RSNode node, RSNetwork network, TileEntity target, CoreTile core) {
        this.node = node;
        this.network = network;
        this.target = target;
        side = node.direction()
            .getOpposite();
        fluids = target instanceof IFluidHandler handler ? new FluidAccess(handler, side) : null;
        other = otherHalf(target);
        if (other == null) {
            primary = core == null ? target : core;
            inventory = target instanceof IInventory inv ? inv : null;
        } else {
            primary = other.xCoord < target.xCoord || other.zCoord < target.zCoord ? other : target;
            TileEntity secondary = primary == target ? other : target;
            inventory = new InventoryLargeChest("container.chestDouble", (IInventory) primary, (IInventory) secondary);
        }
    }

    /** Vanilla's chest lookup unconditionally queries neighboring chunks. Keep both halves loaded-only. */
    private static TileEntity otherHalf(TileEntity tile) {
        if (tile.getClass() != TileEntityChest.class) return null;
        World world = tile.getWorldObj();
        Block block = tile.getBlockType();
        if (block != Blocks.chest && block != Blocks.trapped_chest) return null;
        for (ForgeDirection facing : ForgeDirection.VALID_DIRECTIONS) {
            if (facing.offsetY != 0) continue;
            int x = tile.xCoord + facing.offsetX;
            int z = tile.zCoord + facing.offsetZ;
            if (!world.blockExists(x, tile.yCoord, z) || world.getBlock(x, tile.yCoord, z) != block) continue;
            TileEntity adjacent = world.getTileEntity(x, tile.yCoord, z);
            if (adjacent != null && !adjacent.isInvalid() && adjacent.getClass() == TileEntityChest.class)
                return adjacent;
        }
        return null;
    }

    private static boolean accessible(RSNode node, TileEntity tile) {
        if (!(tile instanceof RSNode remote)) return true;
        if (remote.network == node.network || !remote.online()
            || !RSAccess.authorizes(remote, node.owner, Permission.OPEN)) {
            return false;
        }
        return remote.is("interface") || ((remote.is("disk_drive") || remote.is("disk_interface"))
            && RSAccess.authorizes(remote, node.owner, Permission.CONFIGURE));
    }

    boolean current() {
        return (network == null || (network == node.network && node.online())) && !node.isInvalid()
            && !target.isInvalid()
            && node.direction()
                .getOpposite() == side
            && node.target() == target
            && otherHalf(target) == other
            && (!(target instanceof PortTile port) || (!primary.isInvalid() && port.core() == primary))
            && accessible(node, target);
    }

    private boolean authorized(boolean insert) {
        return !(target instanceof RSNode remote)
            || RSAccess.authorizes(remote, node.owner, insert ? Permission.INSERT : Permission.EXTRACT);
    }

    boolean busy() {
        return VISITING.contains(primary);
    }

    int storageRevision() {
        return primary instanceof CoreTile core ? core.storage.getState() : 0;
    }

    private <T> T guarded(T failure, Supplier<T> operation) {
        if (!VISITING.add(primary)) return failure;
        try {
            return current() ? operation.get() : failure;
        } catch (RuntimeException ex) {
            RefinedStorage.LOG.warn(
                "Error accessing external storage at {}, {}, {}",
                target.xCoord,
                target.yCoord,
                target.zCoord,
                ex);
            return failure;
        } finally {
            VISITING.remove(primary);
        }
    }

    private ItemAccess items() {
        return new ItemAccess(inventory, side.ordinal(), primary instanceof CoreTile core ? core.storage : null);
    }

    private List<ItemAccess> preferredItems(List<ForgeStorage> preferred) {
        if (preferred.isEmpty()) return Collections.emptyList();
        List<ItemAccess> result = new ArrayList<>();
        for (ForgeStorage source : preferred) result.add(source.items());
        return result;
    }

    private List<FluidAccess> preferredFluids(List<ForgeStorage> preferred) {
        if (preferred.isEmpty()) return Collections.emptyList();
        List<FluidAccess> result = new ArrayList<>();
        for (ForgeStorage source : preferred) result.add(source.fluids);
        return result;
    }

    private Map<RSKey, Long> contents() {
        Map<RSKey, Long> totals = new LinkedHashMap<>();
        if (!authorized(false)) return totals;
        List<ForgeStorage> preferred = RSExternal.preferred(this, null);
        if (inventory != null) items().scan(totals, preferredItems(preferred));
        if (fluids != null) fluids.scan(totals, preferredFluids(preferred));
        return totals;
    }

    long count(RSKey key, boolean fuzzy) {
        if (key.isFluid()) return fluids == null ? 0 : guarded(0L, () -> fluids.count(key, fuzzy));
        return inventory == null ? 0 : guarded(0L, () -> items().count(key, fuzzy));
    }

    boolean empty() {
        return guarded(
            false,
            () -> (inventory == null || items().count(null, false) == 0)
                && (fluids == null || fluids.count(null, false) == 0));
    }

    boolean importOne(Predicate<RSKey> attempt) {
        if (network != null || !canView()) return false;
        if (inventory != null) {
            Iterator<RSKey> candidates = guarded(null, () -> items().candidates());
            // Only reading the next candidate runs under the recursion guard. The transfer itself needs to
            // acquire a fresh guard for each simulation and commit against the same machine.
            while (candidates != null && guarded(false, candidates::hasNext)) {
                if (attempt.test(candidates.next())) return true;
            }
        }
        if (fluids != null) {
            Map<RSKey, Long> available = new LinkedHashMap<>();
            if (guarded(false, () -> {
                fluids.scan(available, Collections.emptyList());
                return true;
            })) {
                for (RSKey key : available.keySet()) {
                    if (attempt.test(key)) return true;
                }
            }
        }
        return false;
    }

    @Override
    public Collection<ResourceAmount> getAll() {
        return guarded(Collections.emptyList(), () -> {
            List<ResourceAmount> result = new ArrayList<>();
            contents().forEach((key, amount) -> result.add(new ResourceAmount(key, amount)));
            return result;
        });
    }

    @Override
    public Iterator<ResourceAmount> iterator() {
        Collection<ResourceAmount> current = getAll();
        itemCount = 0;
        fluidCount = 0;
        for (ResourceAmount entry : current) {
            if (((RSKey) entry.resource()).isFluid())
                fluidCount = ResourceCount.saturatedSum(fluidCount, entry.amount());
            else itemCount = ResourceCount.saturatedSum(itemCount, entry.amount());
        }
        return current.iterator();
    }

    @Override
    public long getStored() {
        long total = 0;
        for (ResourceAmount entry : getAll()) total = ResourceCount.saturatedSum(total, entry.amount());
        return total;
    }

    boolean canInsertAll(Collection<ResourceAmount> resources) {
        if (!authorized(true)) return false;
        return guarded(false, () -> {
            Map<RSKey, Long> solid = new LinkedHashMap<>();
            Map<RSKey, Long> liquid = new HashMap<>();
            // CraftDelivery merges repeated requirements. Test the same quantity in a single call, especially
            // for write-only input ports which validate the entire incoming stack instead of the slot limit.
            for (ResourceAmount entry : resources) {
                if (!(entry.resource() instanceof RSKey key)) return false;
                Map<RSKey, Long> pending = key.isFluid() ? liquid : solid;
                long previous = pending.getOrDefault(key, 0L);
                if (entry.amount() > Long.MAX_VALUE - previous) return false;
                pending.put(key, previous + entry.amount());
            }
            if (!liquid.isEmpty() && (fluids == null || !fluids.canInsertAll(liquid))) return false;
            if (solid.isEmpty()) return true;
            if (inventory == null) return false;
            ItemAccess slots = items();
            Map<Integer, ItemStack> reserved = new HashMap<>();
            for (Map.Entry<RSKey, Long> entry : solid.entrySet()) {
                long amount = entry.getValue();
                if (slots.insert(entry.getKey(), amount, false, Collections.emptyList(), reserved) < amount)
                    return false;
            }
            return true;
        });
    }

    boolean permitsInsertion(RSKey key) {
        return authorized(true) && (network == null || (node.config.getInteger("access") != 2 && node.matches(key)));
    }

    boolean permitsExtraction() {
        return canView() && (network == null || node.config.getInteger("access") != 1);
    }

    boolean canView() {
        return authorized(false);
    }

    private boolean voidExcess() {
        if (network == null || !node.config.getBoolean("void") || node.config.getBoolean("blacklist")) return false;
        for (RSKey filter : node.filters) {
            if (filter != null) return true;
        }
        return false;
    }

    private long transfer(ResourceKey resource, long amount, Action action, boolean insert) {
        if (amount <= 0 || !(resource instanceof RSKey key) || (key.isFluid() ? fluids == null : inventory == null))
            return 0;
        boolean execute = action == Action.EXECUTE;
        long result = guarded(0L, () -> {
            if (!(insert ? permitsInsertion(key) : permitsExtraction())) return 0L;
            List<ForgeStorage> preferred = RSExternal.preferred(this, insert ? key : null);
            boolean voidAllowed = insert && voidExcess();
            long moved;
            if (key.isFluid()) {
                voidAllowed = voidAllowed && fluids.exposed();
                moved = fluids.transfer(key, amount, insert, execute, preferredFluids(preferred));
                // Reaching the Forge call limit says nothing about free space in additional tanks.
                if (moved == Integer.MAX_VALUE) voidAllowed = false;
                if (execute && moved > 0) {
                    try {
                        target.markDirty();
                    } catch (RuntimeException ex) {
                        // The handler has already accepted the transfer. Never tell the caller it failed.
                        RefinedStorage.LOG.warn("Error marking {} dirty after a fluid transfer", target.getClass(), ex);
                    }
                }
            } else if (insert) {
                return items().insert(key, amount, execute, preferredItems(preferred), null, voidAllowed);
            } else {
                moved = items().extract(node, key, amount, execute, preferredItems(preferred));
            }
            return voidAllowed ? amount : moved;
        });
        // Mounted operations are refreshed by ExternalStorage itself. Include raw writes by importers, etc.
        if (network == null && execute && result > 0) RSExternal.refresh(primary);
        return result;
    }

    @Override
    public long insert(ResourceKey resource, long amount, Action action, Actor actor) {
        if (target instanceof RSInterfaceNode && RSInterfaceNode.isBalancingTransfer(actor)) return 0;
        return transfer(resource, amount, action, true);
    }

    @Override
    public long extract(ResourceKey resource, long amount, Action action, Actor actor) {
        if (target instanceof RSInterfaceNode && RSInterfaceNode.isBalancingTransfer(actor)) return 0;
        return transfer(resource, amount, action, false);
    }
}
