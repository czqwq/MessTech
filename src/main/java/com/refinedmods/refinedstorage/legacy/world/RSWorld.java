package com.refinedmods.refinedstorage.legacy.world;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
import com.refinedmods.refinedstorage.legacy.automation.RSAutomation;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Server work shared by the Constructor and Destructor. One invocation only ever targets the facing cell. */
public final class RSWorld {

    private static final String PENDING = "rsWorldReturn";
    private static final Actor CONSTRUCTOR = () -> "Constructor";
    private static final Actor DESTRUCTOR = () -> "Destructor";
    private static final Map<RSNode, PanelDrop> ACTIVE = new IdentityHashMap<>();

    final RSNode node;
    final WorldServer world;
    final ForgeDirection direction;
    final int x;
    final int y;
    final int z;
    final Actor actor;
    final RootStorage storage;
    final WorldPlayer player;

    private RSWorld(RSNode node, WorldServer world, ForgeDirection direction, WorldPlayer player) {
        this.node = node;
        this.world = world;
        this.direction = direction;
        this.x = node.xCoord + direction.offsetX;
        this.y = node.yCoord + direction.offsetY;
        this.z = node.zCoord + direction.offsetZ;
        this.actor = node.is("constructor") ? CONSTRUCTOR : DESTRUCTOR;
        this.storage = node.network.storage();
        this.player = player;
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
        try (PanelDrop ignored = new PanelDrop(node)) {
            if (!node.online()) return;
            RSWorld work = new RSWorld(node, world, direction, player);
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

    public static int constructorState(RSNode node, int index) {
        if (node == null || !node.is("constructor")) return RSAutomation.OK;
        int state = RSAutomation.status(node, index);
        return state == RSAutomation.RETURN_BLOCKED && !node.data.hasKey(PENDING) ? RSAutomation.OK : state;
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
        return allowed(action, false);
    }

    boolean allowed(PlayerInteractEvent.Action action, boolean support) {
        if (!canEdit(player.getHeldItem()) || (support && (y <= 0 || !world.canMineBlock(player, x, y - 1, z)))) {
            return false;
        }
        int face = (support ? ForgeDirection.UP : direction.getOpposite()).ordinal();
        PlayerInteractEvent event = ForgeEventFactory
            .onPlayerInteract(player, action, x, support ? y - 1 : y, z, face, world);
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
        if (node.isInvalid() && !key.isFluid() && !hasDrop(node)) {
            // A third-party removal may bypass the block's break callback altogether.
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

    /**
     * An inventory, block or event callback can break the panel while we are still learning how much
     * was accepted. In that case the block item must wait until the balance has been settled.
     * Only holds references during a single server-side invocation of tick.
     */
    static final class PanelDrop implements AutoCloseable {

        private final RSNode node;
        private ItemStack stack;
        private boolean creative;

        PanelDrop(RSNode node) {
            this.node = node;
            ACTIVE.put(node, this);
        }

        @Override
        public void close() {
            if (ACTIVE.remove(node) != this || stack == null) return;
            writeDrop(node, stack);
            if (!creative || stack.hasTagCompound()) node.drop(stack);
        }
    }

    private static boolean hasDrop(RSNode node) {
        PanelDrop active = ACTIVE.get(node);
        return active != null && active.stack != null;
    }

    public static boolean deferDrop(RSNode node, ItemStack stack, boolean creative) {
        PanelDrop active = ACTIVE.get(node);
        if (active == null || stack == null) return false;
        if (active.stack == null) {
            active.stack = stack;
            active.creative = creative;
        }
        return true;
    }

    public static void writeDrop(RSNode node, ItemStack drop) {
        if (drop == null || ACTIVE.containsKey(node) || !node.data.hasKey(PENDING, NBT.TAG_COMPOUND)) return;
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
        boolean fluid = pending.hasKey("fluid", NBT.TAG_STRING);
        if (pending.hasKey("fluid") == pending.hasKey("item") || !pending.hasKey("amount", NBT.TAG_INT)
            || (fluid ? pending.getString("fluid")
                .isEmpty() || pending.hasKey("meta")
                : pending.getString("item")
                    .isEmpty() || !pending.hasKey("meta", NBT.TAG_INT)
                    || pending.getInteger("meta") < 0)
            || (pending.hasKey("tag") && !pending.hasKey("tag", NBT.TAG_COMPOUND))
            || amount <= 0
            || amount > (fluid ? FluidContainerRegistry.BUCKET_VOLUME : 64)) return;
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
