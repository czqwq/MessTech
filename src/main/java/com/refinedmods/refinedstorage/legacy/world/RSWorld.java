package com.refinedmods.refinedstorage.legacy.world;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fluids.FluidContainerRegistry;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Server work shared by the Constructor and Destructor. One invocation only ever targets the facing cell. */
public final class RSWorld {

    private static final String PENDING = "rsWorldReturn";
    private static final Actor CONSTRUCTOR = () -> "Constructor";
    private static final Actor DESTRUCTOR = () -> "Destructor";

    final RSNode node;
    final WorldServer world;
    final ForgeDirection direction;
    final int x;
    final int y;
    final int z;
    final Actor actor;
    final RootStorage storage;
    final WorldPlayer player;
    final boolean requestCrafting;

    private RSWorld(RSNode node, WorldServer world, ForgeDirection direction, WorldPlayer player,
        boolean requestCrafting) {
        this.node = node;
        this.world = world;
        this.direction = direction;
        this.x = node.xCoord + direction.offsetX;
        this.y = node.yCoord + direction.offsetY;
        this.z = node.zCoord + direction.offsetZ;
        this.actor = node.is("constructor") ? CONSTRUCTOR : DESTRUCTOR;
        this.storage = node.network.storage();
        this.player = player;
        this.requestCrafting = requestCrafting;
    }

    public static void tick(RSNode node) {
        if (!(node.getWorldObj() instanceof WorldServer world) || !node.online()
            || (!node.is("constructor") && !node.is("destructor"))) return;
        // ConstructorDestructorConstants.DEFAULT_WORK_TICK_RATE and UpgradeContainer.notifyListeners.
        // Stagger different faces to avoid a once-per-second burst across large farms.
        int interval = 20 - 2 * Math.min(4, node.upgrades("speed_upgrade"));
        long clock = world.getTotalWorldTime() + node.xCoord * 31L + node.yCoord * 17L + node.zCoord;
        if (clock % interval != 0) return;
        ForgeDirection direction = node.direction();
        if (direction == ForgeDirection.UNKNOWN || world.captureBlockSnapshots
            || world.restoringBlockSnapshots
            || !world.capturedBlockSnapshots.isEmpty()) return;
        if (!node.data.hasKey(PENDING) && !world.blockExists(
            node.xCoord + direction.offsetX,
            node.yCoord + direction.offsetY,
            node.zCoord + direction.offsetZ)) return;

        WorldPlayer player = WorldPlayer.acquire(world, node, direction);
        if (player == null) return;
        try {
            // Throttle missing-input calculations in line with RSAutomation.request.
            boolean request = clock % (interval * ((20 + interval - 1) / interval)) == 0;
            RSWorld work = new RSWorld(node, world, direction, player, request);
            if (work.pending()) {
                work.refund();
            } else if (work.loaded()) {
                if (node.is("constructor")) WorldConstructor.run(work);
                else WorldDestructor.run(work);
            }
        } finally {
            player.release(node);
        }
    }

    boolean loaded() {
        return node.online() && !node.isInvalid()
            && node.network.storage() == storage
            && node.direction() == direction
            && world.blockExists(x, y, z)
            && world.blockExists(node.xCoord, node.yCoord, node.zCoord);
    }

    boolean pending() {
        return node.data.hasKey(PENDING, NBT.TAG_COMPOUND);
    }

    boolean mayChangeBlock() {
        // Neighbor notifications in this Forge version can load an otherwise unloaded chunk.
        return loaded() && !world.captureBlockSnapshots
            && !world.restoringBlockSnapshots
            && world.capturedBlockSnapshots.isEmpty()
            && world.checkChunksExist(x - 1, y, z - 1, x + 1, y, z + 1);
    }

    boolean canEdit(ItemStack held) {
        int face = direction.getOpposite()
            .ordinal();
        return loaded() && world.canMineBlock(player, x, y, z) && player.canPlayerEdit(x, y, z, face, held);
    }

    boolean allowed(PlayerInteractEvent.Action action) {
        int face = direction.getOpposite()
            .ordinal();
        if (!canEdit(player.getHeldItem())) return false;
        PlayerInteractEvent event = ForgeEventFactory.onPlayerInteract(player, action, x, y, z, face, world);
        return !event.isCanceled() && event.useBlock != Event.Result.DENY
            && event.useItem != Event.Result.DENY
            && loaded();
    }

    AxisAlignedBB bounds() {
        return AxisAlignedBB.getBoundingBox(x, y, z, x + 1, y + 1, z + 1);
    }

    boolean sameBlock(Block block, int meta) {
        return loaded() && world.getBlock(x, y, z) == block && world.getBlockMetadata(x, y, z) == meta;
    }

    /**
     * A placement veto or a changed external inventory can strand a debit. Only this one remainder can exist,
     * and it blocks further work until accepted. It is never copied by a configuration card.
     */
    void returnResource(RSKey key, int amount) {
        if (amount <= 0) return;
        if (node.online() && !node.isInvalid()) {
            long accepted = node.network.storage()
                .insert(key, amount, Action.EXECUTE, actor);
            if (accepted >= amount) return;
            amount -= (int) accepted;
        }
        if (node.isInvalid() && !key.isFluid()) {
            // A callback may have already broken the machine and written its block drop.
            node.drop(key.item(amount));
            return;
        }
        NBTTagCompound pending = key.write();
        pending.setInteger("amount", amount);
        node.data.setTag(PENDING, pending);
        node.markDirty();
    }

    private void refund() {
        if (!node.online() || node.isInvalid()) return;
        NBTTagCompound pending = node.data.getCompoundTag(PENDING);
        RSKey key = RSKey.read(pending);
        int amount = pending.getInteger("amount");
        if (key == null || amount <= 0) return;
        long accepted = node.network.storage()
            .insert(key, amount, Action.EXECUTE, actor);
        if (accepted <= 0) return;
        if (accepted >= amount) node.data.removeTag(PENDING);
        else pending.setInteger("amount", amount - (int) accepted);
        node.markDirty();
    }

    public static void writeDrop(RSNode node, ItemStack drop) {
        if (drop == null || !node.data.hasKey(PENDING, NBT.TAG_COMPOUND)) return;
        if (!drop.hasTagCompound()) drop.setTagCompound(new NBTTagCompound());
        drop.getTagCompound()
            .setTag(
                PENDING,
                node.data.getCompoundTag(PENDING)
                    .copy());
    }

    public static void readDrop(RSNode node, ItemStack drop) {
        if ((!node.is("constructor") && !node.is("destructor")) || drop == null
            || !drop.hasTagCompound()
            || !drop.getTagCompound()
                .hasKey(PENDING, NBT.TAG_COMPOUND))
            return;
        NBTTagCompound pending = drop.getTagCompound()
            .getCompoundTag(PENDING);
        int amount = pending.getInteger("amount");
        if (amount <= 0 || amount > (pending.hasKey("fluid") ? FluidContainerRegistry.BUCKET_VOLUME : 64)) return;
        node.data.setTag(PENDING, pending.copy());
        node.markDirty();
    }

    @SideOnly(Side.CLIENT)
    public static void tooltip(ItemStack stack, List<String> lines) {
        if (!stack.hasTagCompound() || !stack.getTagCompound()
            .hasKey(PENDING, NBT.TAG_COMPOUND)) return;
        NBTTagCompound pending = stack.getTagCompound()
            .getCompoundTag(PENDING);
        RSKey key = RSKey.read(pending);
        String text = key == null ? StatCollector.translateToLocal("refinedstorage.world.unknown")
            : StatCollector.translateToLocalFormatted(
                key.isFluid() ? "refinedstorage.world.pending.fluid" : "refinedstorage.world.pending.item",
                pending.getInteger("amount"),
                key.name());
        lines.add(EnumChatFormatting.GOLD + text);
    }
}
