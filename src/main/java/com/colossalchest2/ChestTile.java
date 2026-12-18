package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;

import java.util.Arrays;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import com.colossalchest2.capability.StorageSignals;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.DisplayStats;
import com.colossalchest2.storage.Stacks;

public class ChestTile extends TileEntity {

    public boolean bound;
    private volatile boolean renderedByCore;

    public boolean renderedByCore() {
        return this instanceof CoreTile core ? core.shape != null : renderedByCore;
    }

    private void updateClientBinding() {
        boolean next = bound && core() != null;
        if (next != renderedByCore) {
            renderedByCore = next;
            worldObj.markBlockRangeForRenderUpdate(xCoord, yCoord, zCoord, xCoord, yCoord, zCoord);
        }
    }

    boolean swapping;
    EntityPlayer breaker;
    private int cx, cy, cz;
    public final ItemStack[] filters = new ItemStack[9];
    public int mode, range = radius, disabled, signal;
    public final DisplayStats[] stats = new DisplayStats[6];
    private long clicked;
    private UUID lastPlayer;
    private int lastFace;

    public ChestTile() {
        Arrays.fill(stats, DisplayStats.EMPTY);
    }

    public ChestBlock block() {
        return (ChestBlock) getBlockType();
    }

    boolean belongs(CoreTile core) {
        return bound && cx == core.xCoord && cy == core.yCoord && cz == core.zCoord;
    }

    public CoreTile core() {
        if (this instanceof CoreTile self) return self.shape == null ? null : self;
        if (!bound || worldObj == null || !worldObj.blockExists(cx, cy, cz)) return null;
        if (worldObj.getTileEntity(cx, cy, cz) instanceof CoreTile core && core.shape != null
            && !core.shape.outside(xCoord, yCoord, zCoord)) return core;
        return null;
    }

    void bind(CoreTile core) {
        bound = core != null;
        if (bound) {
            cx = core.xCoord;
            cy = core.yCoord;
            cz = core.zCoord;
        }
        sync();
        if (!bound) setSignal(0);
    }

    void sync() {
        markDirty();
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
    }

    private void setSignal(int strength) {
        if (strength != signal) {
            signal = strength;
            worldObj.notifyBlocksOfNeighborChange(xCoord, yCoord, zCoord, getBlockType());
            sync();
        }
    }

    @Override
    public void updateEntity() {
        if (!bound) return;
        if (worldObj.isRemote) {
            if ((worldObj.getTotalWorldTime() + xCoord + zCoord) % 10 == 0) updateClientBinding();
            return;
        }
        if (block().part != Part.MAGNET && worldObj.getTotalWorldTime() % 10 != 0) return;
        CoreTile core = core();
        if (core == null) {
            if (worldObj.blockExists(cx, cy, cz)) bind(null);
            return;
        }
        Part part = block().part;
        if (part == Part.MAGNET && magnetEnabled) magnet(core);
        if (worldObj.getTotalWorldTime() % 10 != 0) return;
        if (part == Part.REDSTONE) {
            setSignal(
                filters[0] == null ? StorageSignals.getComparatorSignal(core.storage)
                    : StorageSignals.getComparatorSignal(core.storage, filters[0]));
        } else if (part == Part.DISPLAY) updateStats(core.storage);
    }

    void updateStats(ChestStorage storage) {
        boolean changed = false;
        for (int i = 0; i < 6; i++) {
            DisplayStats next = DisplayStats.of(storage, filters[i]);
            changed |= !next.equals(stats[i]);
            stats[i] = next;
        }
        if (changed) sync();
    }

    public boolean enabled(int face, int option) {
        return (disabled & (1 << (face * 4 + option))) == 0;
    }

    private void magnet(CoreTile core) {
        Shape s = core.shape;
        AxisAlignedBB reach = AxisAlignedBB
            .getBoundingBox(s.x(), s.y(), s.z(), s.x() + s.size(), s.y() + s.size(), s.z() + s.size())
            .expand(.25, .25, .25);
        AxisAlignedBB box = AxisAlignedBB.getBoundingBox(xCoord, yCoord, zCoord, xCoord + 1, yCoord + 1, zCoord + 1)
            .expand(range, range, range);
        for (Object obj : worldObj.getEntitiesWithinAABB(EntityItem.class, box)) {
            EntityItem item = (EntityItem) obj;
            if (item.isDead || item.delayBeforeCanPickup > 0) continue;
            ItemStack stack = item.getEntityItem();
            if (reach.intersectsWith(item.boundingBox)) {
                int n = (int) core.storage.insertAutomated(stack, stack.stackSize, false);
                if (n == stack.stackSize) item.setDead();
                else if (n > 0) item.setEntityItemStack(Stacks.copy(stack, stack.stackSize - n));
            } else if (core.storage.insertAutomated(stack, 1, true) > 0) {
                double dx = xCoord + .5 - item.posX, dy = yCoord + .5 - item.posY, dz = zCoord + .5 - item.posZ;
                double speed = .25 / Math.sqrt(dx * dx + dy * dy + dz * dz);
                item.motionX = dx * speed;
                item.motionY = dy * speed + .04;
                item.motionZ = dz * speed;
                item.velocityChanged = true;
            }
        }
    }

    static void give(EntityPlayer player, ItemStack stack) {
        if (stack == null) return;
        player.inventory.addItemStackToInventory(stack);
        if (stack.stackSize > 0) player.dropPlayerItemWithRandomChoice(stack, false);
    }

    boolean deposit(EntityPlayer player, int face, ChestStorage storage) {
        ItemStack held = player.getHeldItem();
        long now = worldObj.getTotalWorldTime();
        boolean all = player.getUniqueID()
            .equals(lastPlayer) && face == lastFace
            && now - clicked <= 10;
        if (held == null && !all) return false;
        if (held != null && filters[face] != null && !Stacks.same(held, filters[face])) return false;
        clicked = now;
        lastFace = face;
        lastPlayer = all ? null : player.getUniqueID();
        if (filters[face] == null && Stacks.canStore(held)) {
            filters[face] = Stacks.one(held);
            sync();
        }
        if (filters[face] == null) return false;
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if ((all || stack == held) && Stacks.same(stack, filters[face])) {
                int n = (int) storage.insert(stack, stack.stackSize, false);
                if (n > 0) player.inventory.decrStackSize(i, n);
            }
        }
        updateStats(storage);
        return true;
    }

    protected void writeView(NBTTagCompound tag) {
        if (bound) tag.setIntArray("core", new int[] { cx, cy, cz });
        tag.setInteger("disabled", disabled);
        tag.setInteger("mode", mode);
        tag.setInteger("range", range);
        tag.setInteger("signal", signal);
        for (int i = 0; i < filters.length; i++) Stacks.put(tag, "filter" + i, filters[i]);
        if (block().part == Part.DISPLAY) for (int i = 0; i < 6; i++) {
            if (filters[i] != null) tag.setTag("stats" + i, stats[i].toTag());
        }
    }

    private void readBinding(NBTTagCompound tag) {
        int[] pos = tag.getIntArray("core");
        bound = pos.length == 3;
        if (bound) {
            cx = pos[0];
            cy = pos[1];
            cz = pos[2];
        }
        disabled = tag.getInteger("disabled");
    }

    protected void readView(NBTTagCompound tag) {
        readBinding(tag);
        mode = Math.max(0, Math.min(2, tag.getInteger("mode")));
        range = Math.max(1, Math.min(maxRadius, tag.getInteger("range")));
        signal = tag.getInteger("signal");
        for (int i = 0; i < filters.length; i++) filters[i] = Stacks.get(tag, "filter" + i);
        if (block().part == Part.DISPLAY) {
            for (int i = 0; i < 6; i++) {
                stats[i] = DisplayStats.fromTag(tag.getCompoundTag("stats" + i));
            }
        }
    }

    @Override
    public Packet getDescriptionPacket() {
        NBTTagCompound tag = new NBTTagCompound();
        writeView(tag);
        if (Arrays.stream(filters)
            .anyMatch(stack -> stack != null && stack.hasTagCompound()) && !PackedCores.fitsPacket(tag)) {
            for (int i = 0; i < filters.length; i++) PackedCores.simplify(tag, "filter" + i);
        }
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 0, tag);
    }

    @Override
    public void onDataPacket(NetworkManager manager, S35PacketUpdateTileEntity packet) {
        readView(packet.func_148857_g());
        updateClientBinding();
        worldObj.markBlockRangeForRenderUpdate(xCoord, yCoord, zCoord, xCoord, yCoord, zCoord);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        if (bound) tag.setIntArray("core", new int[] { cx, cy, cz });
        tag.setInteger("disabled", disabled);
        tag.setInteger("mode", mode);
        tag.setInteger("range", range);
        tag.setInteger("signal", signal);
        for (int i = 0; i < filters.length; i++) Stacks.put(tag, "filter" + i, filters[i]);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        readBinding(tag);
        mode = Math.max(0, Math.min(2, tag.getInteger("mode")));
        range = Math.max(1, Math.min(maxRadius, tag.getInteger("range")));
        signal = tag.getInteger("signal");
        for (int i = 0; i < filters.length; i++) filters[i] = Stacks.get(tag, "filter" + i);
    }
}
