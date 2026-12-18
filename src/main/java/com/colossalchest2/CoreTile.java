package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;

import com.colossalchest2.api.IChest;
import com.colossalchest2.api.block.ChestMemberBlock;
import com.colossalchest2.api.upgrade.ChestUpgrade;
import com.colossalchest2.storage.CapacityProfile;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.CompressionFamilies;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

public class CoreTile extends PortTile implements IChest {

    public final ChestStorage storage = new ChestStorage(1, CapacityProfile.ofDepth(1));
    public final ItemStack[] upgrades = new ItemStack[64];
    public Shape shape;
    public int[] decorations = new int[0];
    public int facing = 3;

    private boolean notifyComparators;
    private Map<ChestUpgrade, Integer> installed = Map.of();
    private List<ChestTile> listeners = List.of();
    private int targetSlots = 1;

    public World getLevel() {
        return worldObj;
    }

    public ChunkCoordinates getCorePos() {
        return new ChunkCoordinates(xCoord, yCoord, zCoord);
    }

    public Tier getChestMaterial() {
        return block().tier;
    }

    public int getChestSize() {
        return shape == null ? 0 : shape.size();
    }

    public boolean isFormed() {
        return !isInvalid() && shape != null;
    }

    public int getSlotCount() {
        return storage.getSlotCount();
    }

    public ItemStack getSlotType(int slot) {
        return storage.getSlotType(slot);
    }

    public long getSlotAmount(int slot) {
        return storage.getSlotAmount(slot);
    }

    public int getUpgradeCount(ChestUpgrade upgrade) {
        return count(upgrade);
    }

    public long insert(ItemStack type, long amount, boolean simulate) {
        return isFormed() && !worldObj.isRemote ? storage.insertAutomated(type, amount, simulate) : 0;
    }

    public long extract(ItemStack type, long amount, boolean simulate) {
        return isFormed() && !worldObj.isRemote ? storage.extract(type, amount, simulate) : 0;
    }

    private int lastSignal = -1;
    private boolean loading;
    private NBTTagCompound pendingCore;
    private boolean validationRequested = true;

    public void requestValidation() {
        validationRequested = true;
    }

    private int viewers;
    public float lid, lastLid;

    public CoreTile() {
        storage.addListener(i -> {
            if (!loading && worldObj != null && !worldObj.isRemote) {
                worldObj.markTileEntityChunkModified(xCoord, yCoord, zCoord, this);
                notifyComparators = true;
            }
        });
    }

    public int count(ChestUpgrade upgrade) {
        int count = 0;
        for (ItemStack stack : upgrades) if (stack != null && stack.getItem() == upgrade.item) count++;
        return count;
    }

    public boolean has(ChestUpgrade upgrade) {
        return count(upgrade) > 0;
    }

    private boolean configure(boolean check) {
        Map<ChestUpgrade, Integer> next = new LinkedHashMap<>();
        for (ItemStack stack : upgrades) {
            if (stack != null && stack.getItem() instanceof ChestItem item && item.upgrade != null)
                next.merge(item.upgrade, 1, Integer::sum);
        }
        CapacityProfile.Builder builder = CapacityProfile.builder(depth[shape.size()])
            .maxItemsPerSlot(maxItems)
            .acceptNonStackables(acceptTools);
        long total = baseSlots;
        for (Map.Entry<ChestUpgrade, Integer> entry : next.entrySet()) {
            entry.getKey()
                .applyProfile(builder, entry.getValue());
            total += Math.max(
                0,
                entry.getKey()
                    .getExtraSlots(entry.getValue()));
        }
        CapacityProfile profile = builder.build();
        int slots = (int) Math.min(maxSlots, total);
        if (check) {
            if (slots < targetSlots && !storage.validateSlotCount(slots)
                .isOk()) return false;
            if (profile.depth() < storage.getProfile()
                .depth() || profile.nonStackableCapacity()
                    < storage.getProfile()
                        .nonStackableCapacity()) {
                if (!storage.validateProfile(profile)
                    .isOk()) return false;
            }
            if (storage.isCompressing() && !has(Upgrade.COMPRESSION)) {
                for (DeepSlot slot : storage.snapshotSlots()) if (slot.getRemainder() != 0) return false;
            }
        }
        // A lower server limit must not truncate occupied slots in an old save.
        installed = next;
        storage.setInsertFilter(type -> {
            for (Map.Entry<ChestUpgrade, Integer> entry : next.entrySet()) if (!entry.getKey()
                .canInsert(this, type, entry.getValue())) return false;
            return true;
        });
        targetSlots = slots;
        storage.setSlotLimit(slots);
        storage.setSlotCount(slots);
        storage.forceProfile(profile);
        if (has(Upgrade.COMPRESSION) != storage.isCompressing()) {
            storage.setCompression(has(Upgrade.COMPRESSION) ? () -> CompressionFamilies.INSTANCE : null);
        }
        if (!has(Upgrade.LOCK)) storage.clearLocks();
        if (!has(Upgrade.VOID)) storage.clearVoids();
        return true;
    }

    int visibleSockets() {
        int n = block().tier.sockets();
        for (int i = upgrades.length - 1; i >= n; i--) if (upgrades[i] != null) return i + 1;
        return n;
    }

    boolean changeUpgrade(int i, ItemStack item) {
        if (shape == null || i < 0 || i >= upgrades.length || item != null && i >= block().tier.sockets()) return false;
        ItemStack old = upgrades[i];
        if (item != null) {
            if (old != null || !(item.getItem() instanceof ChestItem part)
                || part.upgrade == null
                || count(part.upgrade) >= part.upgrade.limit(block().tier)) return false;
        }
        if (old != null && old.getItem() instanceof ChestItem part
            && part.upgrade != null
            && !part.upgrade.getRemovalProblems(storage)
                .isEmpty())
            return false;
        upgrades[i] = Stacks.one(item);
        if (!configure(true)) {
            upgrades[i] = old;
            return false;
        }
        markDirty();
        sync();
        return true;
    }

    void unform() {
        Shape old = shape;
        if (old == null) return;
        shape = null;
        listeners = List.of();
        decorations = new int[0];
        for (ChestTile tile : old.members(worldObj)) if (tile.belongs(this)) tile.bind(null);
        viewers = 0;
        sync();
    }

    void validateShape() {
        if (swapping || isInvalid() || worldObj.isRemote) return;
        // Forge can cancel the placement after onBlockPlacedBy. Wait for the live tile.
        if (pendingCore != null) {
            if (worldObj.captureBlockSnapshots || worldObj.restoringBlockSnapshots
                || worldObj.getTileEntity(xCoord, yCoord, zCoord) != this
                || !PackedCores.unpack(worldObj, pendingCore, this)) return;
            pendingCore = null;
            markDirty();
        }
        if (shape != null) {
            if (shape.valid(this)) return;
            unform();
        }
        shape = Shape.find(this);
        if (shape == null) {
            if (bound) bind(null);
            return;
        }
        double dx = shape.x() + (shape.size() - 1) / 2D - xCoord;
        double dz = shape.z() + (shape.size() - 1) / 2D - zCoord;
        facing = Math.abs(dx) > Math.abs(dz) || (dx != dz && shape.size() == 2) ? (Math.round(dx) > 0 ? 4 : 5)
            : (Math.round(dz) > 0 ? 2 : 3);
        configure(false);
        List<ChestTile> members = shape.members(worldObj);
        listeners = new java.util.ArrayList<>();
        for (ChestTile tile : members) if (tile.block() instanceof ChestMemberBlock) listeners.add(tile);
        decorations = members.stream()
            .filter(t -> t.block().part != Part.WALL)
            .mapToInt(t -> (t.xCoord - shape.x()) << 8 | (t.yCoord - shape.y()) << 4 | t.zCoord - shape.z())
            .toArray();
        for (ChestTile tile : members) tile.bind(this);
        lastSignal = -1;
        notifyComparators = true;
        ChestAchievements.formed(this);
        sync();
    }

    @Override
    public void updateEntity() {
        if (worldObj.isRemote) {
            lastLid = lid;
            float speed = ChestSounds.lidSpeed(shape == null ? 1 : shape.size());
            lid = Math.min(1, Math.max(0, lid + (viewers > 0 ? speed : -speed)));
        } else if (validationRequested || (worldObj.getTotalWorldTime() + xCoord + zCoord) % 20 == 0) {
            validationRequested = false;
            validateShape();
        }
        if (!worldObj.isRemote && shape != null) {
            for (Map.Entry<ChestUpgrade, Integer> entry : installed.entrySet()) {
                if (!isFormed()) return;
                entry.getKey()
                    .tick(this, entry.getValue());
            }
        }
        if (notifyComparators && shape != null && !worldObj.isRemote) {
            notifyComparators = false;
            if (storage.getSlotCount() > targetSlots) storage.setSlotCount(targetSlots);
            for (ChestTile tile : listeners) {
                if (!tile.isInvalid() && tile.core() == this && tile.block() instanceof ChestMemberBlock wall)
                    wall.onChestContentsChanged(tile, this);
                if (!isFormed()) return;
            }
            int signal = com.colossalchest2.capability.StorageSignals.getComparatorSignal(storage);
            if (signal == lastSignal) return;
            lastSignal = signal;
            for (ChestTile t : shape.members(worldObj))
                worldObj.func_147453_f(t.xCoord, t.yCoord, t.zCoord, t.getBlockType());
        }
    }

    void view(int delta) {
        if (worldObj.isRemote || shape == null) return;
        boolean open = viewers > 0;
        viewers = Math.max(0, viewers + delta);
        if (open != (viewers > 0)) {
            ChestSounds.play(worldObj, shape.x(), shape.y(), shape.z(), shape.size(), !open);
            sync();
        }
    }

    @Override
    public double getMaxRenderDistanceSquared() {
        return 128 * 128;
    }

    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        if (shape == null) return super.getRenderBoundingBox();
        int n = shape.size();
        return AxisAlignedBB.getBoundingBox(
            shape.x() - n,
            shape.y(),
            shape.z() - n,
            shape.x() + 2 * n,
            shape.y() + 2 * n,
            shape.z() + 2 * n);
    }

    @Override
    protected void writeView(NBTTagCompound tag) {
        super.writeView(tag);
        tag.setInteger("facing", facing);
        tag.setIntArray("decorations", decorations);
        tag.setBoolean("open", viewers > 0);
        if (shape != null) tag.setIntArray("cube", new int[] { shape.x(), shape.y(), shape.z(), shape.size() });

    }

    @Override
    protected void readView(NBTTagCompound tag) {
        super.readView(tag);
        facing = tag.getInteger("facing");
        decorations = tag.getIntArray("decorations");
        viewers = tag.getBoolean("open") ? 1 : 0;
        int[] cube = tag.getIntArray("cube");
        shape = cube.length == 4 ? new Shape(cube[0], cube[1], cube[2], cube[3]) : null;

    }

    NBTTagCompound contents() {
        return pendingCore == null ? Stacks.save(storage, upgrades) : pendingCore;
    }

    void restoreContents(NBTTagCompound data) {
        pendingCore = data.hasKey(PackedCores.REFERENCE) ? (NBTTagCompound) data.copy() : null;
        if (pendingCore == null) Stacks.load(data, storage, upgrades);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setInteger("facing", facing);
        tag.setTag(Stacks.CONTENTS, contents());
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        facing = tag.getInteger("facing");
        loading = true;
        try {
            restoreContents(tag.getCompoundTag(Stacks.CONTENTS));
        } finally {
            loading = false;
        }
    }

    private static void message(EntityPlayer player, String key, Object... args) {
        player.addChatMessage(new ChatComponentTranslation("chest.colossalchests2.material_change." + key, args));
    }

    // Plan both costs together. Never consume a packed, renamed or otherwise tagged core.
    static final class MaterialPlan {

        private final int[] take;
        final int missingWalls;
        final boolean missingCore;

        MaterialPlan(InventoryPlayer inventory, Item wall, int walls, Item core) {
            take = new int[inventory.mainInventory.length];
            boolean needCore = true;
            for (int i = 0; i < take.length; i++) {
                ItemStack stack = inventory.mainInventory[i];
                if (stack == null || stack.stackSize <= 0 || stack.hasTagCompound()) continue;
                if (stack.getItem() != core && stack.getItem() != wall || stack.getItemDamage() != 0) continue;
                if (stack.getItem() == core && needCore) {
                    take[i] = 1;
                    needCore = false;
                } else if (stack.getItem() == wall && walls > 0) {
                    take[i] = Math.min(stack.stackSize, walls);
                    walls -= take[i];
                }
            }
            missingWalls = walls;
            missingCore = needCore;
        }

        boolean complete() {
            return missingWalls == 0 && !missingCore;
        }

        boolean consume(InventoryPlayer inventory) {
            if (!complete()) return false;
            for (int i = 0; i < take.length; i++) if (take[i] > 0) inventory.decrStackSize(i, take[i]);
            inventory.markDirty();
            return true;
        }
    }

    void replaceMaterial(EntityPlayer player, Tier target) {
        validateShape();
        Tier old = block().tier;
        if (shape == null) {
            message(player, "not_formed");
            return;
        }
        if (target == null) {
            message(player, "no_target");
            return;
        }
        ChatComponentTranslation name = new ChatComponentTranslation(target.wall.getUnlocalizedName() + ".name");
        if (target == old) {
            message(player, "same", name);
            return;
        }
        if (shape.size() > target.maxSize) {
            message(player, "too_large", name, target.maxSize);
            return;
        }
        int used = 0;
        for (ChestUpgrade upgrade : Upgrade.values()) {
            int n = count(upgrade);
            if (n > upgrade.limit(target)) {
                message(player, "upgrade_limit", name);
                return;
            }
            used += n;
        }
        if (used > target.sockets()) {
            message(player, "upgrade_slots", name, target.sockets());
            return;
        }
        List<ChestTile> walls = shape.members(worldObj);
        walls.removeIf(tile -> tile.block().part != Part.WALL);
        boolean survival = !player.capabilities.isCreativeMode;
        Item wallItem = Item.getItemFromBlock(target.wall);
        Item coreItem = Item.getItemFromBlock(target.core);
        if (survival) {
            MaterialPlan plan = new MaterialPlan(player.inventory, wallItem, walls.size(), coreItem);
            if (plan.missingWalls > 0) message(player, "missing", walls.size(), name, plan.missingWalls);
            if (plan.missingCore) message(
                player,
                "missing",
                1,
                new ChatComponentTranslation(target.core.getUnlocalizedName() + ".name"),
                1);
            if (!plan.complete()) return;
        }
        Shape original = shape;
        NBTTagCompound data = contents();
        boolean success = false;
        try {
            unform();
            for (ChestTile wall : walls) {
                if (!swap(wall, target.wall)) return;
            }
            if (!swap(this, target.core)) return;
            if (!(worldObj.getTileEntity(xCoord, yCoord, zCoord) instanceof CoreTile replacement)) return;
            Stacks.load(data, replacement.storage, replacement.upgrades);
            int next = 0;
            for (ItemStack stack : replacement.upgrades) if (stack != null) replacement.upgrades[next++] = stack;
            Arrays.fill(replacement.upgrades, next, replacement.upgrades.length, null);
            replacement.facing = facing;
            replacement.validateShape();
            replacement.markDirty();
            if (!original.equals(replacement.shape)) return;
            // Block callbacks may have changed the inventory since the initial check.
            if (survival
                && !new MaterialPlan(player.inventory, wallItem, walls.size(), coreItem).consume(player.inventory))
                return;
            success = true;
        } finally {
            if (!success) {
                for (ChestTile wall : walls) {
                    if (worldObj.getTileEntity(wall.xCoord, wall.yCoord, wall.zCoord) instanceof ChestTile changed
                        && changed.block() == target.wall) swap(changed, old.wall);
                }
                if (worldObj.getTileEntity(xCoord, yCoord, zCoord) instanceof CoreTile changed
                    && changed.block() == target.core) swap(changed, old.core);
                if (worldObj.getTileEntity(xCoord, yCoord, zCoord) instanceof CoreTile restored) {
                    Stacks.load(data, restored.storage, restored.upgrades);
                    restored.facing = facing;
                    restored.validateShape();
                    restored.markDirty();
                }
                message(player, "failed");
            }
        }
        if (survival) {
            give(player, new ItemStack(old.core));
            int remaining = walls.size();
            while (remaining > 0) {
                int n = Math.min(remaining, 64);
                give(player, new ItemStack(old.wall, n));
                remaining -= n;
            }
        }
        ChestAchievements.changed(player);
        message(player, "changed", name);
    }

    private boolean swap(ChestTile tile, ChestBlock replacement) {
        if (worldObj.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile) return false;
        tile.swapping = true;
        try {
            return worldObj.setBlock(tile.xCoord, tile.yCoord, tile.zCoord, replacement, 0, 2);
        } finally {
            tile.swapping = false;
        }
    }
}
