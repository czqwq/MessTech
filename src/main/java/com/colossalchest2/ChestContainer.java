package com.colossalchest2;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.colossalchest2.ColossalChests.Upgrade;
import com.colossalchest2.storage.ChestStorage;
import com.colossalchest2.storage.CompressionFamily;
import com.colossalchest2.storage.DeepSlot;
import com.colossalchest2.storage.Stacks;

public final class ChestContainer extends Container {

    static final int CUSTOM = 7, TAKE = 0, HALF = 1, MOVE = 2, ALL = 3, LOCK = 4, VOID = 5, FORM = 6, INSTALL = 7,
        LOCK_ALL = 8, UNLOCK = 9, VOID_ALL = 10, UNVOID = 11, START = 12, ADD = 13, SPREAD = 14, SINGLE = 15,
        PREVIOUS_FORM = 16;
    private final EntityPlayer player;
    private final Set<Integer> drag = new LinkedHashSet<>();
    private final CoreTile core;
    private final DeepSlot[] sent = new DeepSlot[108];
    private final ItemStack[] previous = new ItemStack[64];
    private int lastSize = -1;
    private ItemStack lastCursor;
    private int lastPreviewState = -1;
    final ChestView snapshot;
    private int sockets;

    public ChestContainer(EntityPlayer player, CoreTile core) {
        this.player = player;
        this.core = core;
        snapshot = player.worldObj.isRemote ? new ChestView() : null;
        sockets = core.visibleSockets();
        if (!player.worldObj.isRemote) {
            int restricted = 0;
            for (int i = 0; i < core.storage.getSlotCount(); i++) if (!core.storage.getSlot(i)
                .isEmpty() && core.storage.isExtractOnly(i)) restricted++;
            if (restricted > 0) player.addChatMessage(
                new net.minecraft.util.ChatComponentTranslation("chest.colossalchests2.restricted", restricted));
        }
        for (int i = 9; i < 36; i++)
            addSlotToContainer(new Slot(player.inventory, i, 8 + i % 9 * 18, 137 + (i / 9 - 1) * 18));
        for (int i = 0; i < 9; i++) addSlotToContainer(new Slot(player.inventory, i, 8 + i * 18, 195));
        core.view(1);
    }

    @Override
    public boolean canInteractWith(EntityPlayer p) {
        Shape s = core.shape;
        if (p != player || s == null
            || core.isInvalid()
            || core.getWorldObj() != p.worldObj
            || p.worldObj.getTileEntity(core.xCoord, core.yCoord, core.zCoord) != core) return false;
        // Let player implementations transform the nearest point for moving structures.
        return p.getDistanceSq(
            Math.max(s.x(), Math.min(p.posX, s.x() + s.size())),
            Math.max(s.y(), Math.min(p.posY, s.y() + s.size())),
            Math.max(s.z(), Math.min(p.posZ, s.z() + s.size()))) <= 64;
    }

    @Override
    public void onContainerClosed(EntityPlayer p) {
        super.onContainerClosed(p);
        core.view(-1);
    }

    private void send(EntityPlayerMP target, int id, NBTTagCompound data) {
        ColossalChests.sendTo(target, new ChestSync(windowId, id, data));
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (!(player instanceof EntityPlayerMP target) || windowId == 0 || player.openContainer != this) return;
        ChestStorage storage = core.storage;
        boolean reset = storage.getSlotCount() != lastSize;
        for (int i = 0; i < previous.length; i++) reset |= !ItemStack.areItemStacksEqual(previous[i], core.upgrades[i]);
        if (reset) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("sockets", sockets = core.visibleSockets());
            tag.setInteger("size", lastSize = storage.getSlotCount());
            for (int i = 0; i < previous.length; i++) {
                previous[i] = Stacks.one(core.upgrades[i]);
                Stacks.put(tag, "upgrade" + i, previous[i]);
            }
            if (!PackedCores.fitsPacket(tag))
                for (int i = 0; i < previous.length; i++) PackedCores.simplify(tag, "upgrade" + i);
            send(target, ChestSync.HEADER, tag);
        }
        for (int i = 0; i < lastSize; i++) {
            DeepSlot slot = storage.getSlot(i);
            if (!reset && sent[i] == slot) continue;
            sent[i] = slot;
            if (reset && slot.isEmpty()) continue;
            NBTTagCompound tag = Stacks.writeSlot(slot);
            tag.setLong("capacity", storage.getCapacity(i));
            tag.setBoolean("extractOnly", storage.isExtractOnly(i));
            if (!slot.isEmpty() && !PackedCores.fitsPacket(tag)) {
                PackedCores.simplify(tag, "type");
                PackedCores.simplify(tag, "form");
                tag.removeTag("family");
                tag.setBoolean("simplified", true);
            }
            send(target, i, tag);
        }
        // Preview the actual cursor on the server, including filters, compression and configured limits.
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor == null) {
            lastCursor = null;
        } else if (reset || lastPreviewState != storage.getState() || !Stacks.same(cursor, lastCursor)) {
            int[] spaces = new int[lastSize];
            for (int i = 0; i < lastSize; i++) spaces[i] = (int) storage.insert(i, cursor, Integer.MAX_VALUE, true);
            NBTTagCompound tag = new NBTTagCompound();
            tag.setIntArray("room", spaces);
            send(target, ChestSync.ROOM, tag);
            lastCursor = Stacks.one(cursor);
            lastPreviewState = storage.getState();
        }
    }

    @Override
    public ItemStack slotClick(int id, int button, int mode, EntityPlayer p) {
        if (mode != CUSTOM && mode != 1) return super.slotClick(id, button, mode, p);
        if (!(p instanceof EntityPlayerMP server) || !canInteractWith(p)) return null;
        if (mode == 1) transferStackInSlot(p, id);
        else action(id, button);
        // Run before vanilla suppresses echoes, as custom clicks are server-authoritative.
        detectAndSendChanges();
        server.updateHeldItem();
        return null;
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        if (index < 0 || index >= 36 || p.worldObj.isRemote || !canInteractWith(p)) return null;
        Slot slot = getSlot(index);
        ItemStack stack = slot.getStack();
        if (stack == null) return null;
        if (stack.getItem() instanceof ChestItem upgrade && upgrade.upgrade != null) {
            for (int i = 0; i < sockets; i++) if (core.changeUpgrade(i, stack)) {
                slot.decrStackSize(1);
                return null;
            }
        }
        int moved = (int) core.storage.insert(stack, stack.stackSize, false);
        if (moved > 0) slot.decrStackSize(moved);
        return null;
    }

    static int spread(Set<Integer> slots, int count, boolean single, java.util.function.IntBinaryOperator insert) {
        if (slots.isEmpty()) return count;
        int per = single ? 1 : Math.max(1, count / slots.size());
        for (int index : slots) {
            if (count <= 0) break;
            count -= insert.applyAsInt(index, Math.min(per, count));
        }
        return count;
    }

    private void action(int id, int action) {
        ChestStorage storage = core.storage;
        ItemStack cursor = player.inventory.getItemStack();
        if (action == INSTALL) {
            if (id < 0 || id >= sockets) return;
            ItemStack old = core.upgrades[id];
            if (cursor == null && old == null) return;
            if (core.changeUpgrade(id, cursor)) {
                player.inventory.setItemStack(cursor == null ? old : Stacks.copy(cursor, cursor.stackSize - 1));
            } else
                player.addChatMessage(new net.minecraft.util.ChatComponentTranslation("gui.colossalchests2.refused"));
            return;
        }
        if (action == LOCK_ALL && core.has(Upgrade.LOCK)) storage.lockAllFilled();
        if (action == UNLOCK && core.has(Upgrade.LOCK)) storage.clearLocks();
        if (action == VOID_ALL && core.has(Upgrade.VOID)) storage.voidAllFilled();
        if (action == UNVOID && core.has(Upgrade.VOID)) storage.clearVoids();
        if (action == START) drag.clear();
        if (action == SPREAD || action == SINGLE) {
            if (cursor != null) {
                cursor.stackSize = spread(
                    drag,
                    cursor.stackSize,
                    action == SINGLE,
                    (i, n) -> i >= storage.getSlotCount() ? 0 : (int) storage.insert(i, cursor, n, false));
                if (cursor.stackSize <= 0) player.inventory.setItemStack(null);
            }
            drag.clear();
        }
        if (id < 0 || id >= storage.getSlotCount()) return;
        DeepSlot slot = storage.getSlot(id);
        ItemStack type = storage.getExtractionType(id);
        switch (action) {
            case ADD -> drag.add(id);
            case LOCK -> {
                if (core.has(Upgrade.LOCK)) storage.setLocked(id, !slot.isLocked());
            }
            case VOID -> {
                if (core.has(Upgrade.VOID)) storage.setVoiding(id, !slot.isVoiding());
            }
            case FORM, PREVIOUS_FORM -> {
                CompressionFamily family = storage.slotFamily(id)
                    .orElse(null);
                if (family != null) storage.setCompressionForm(
                    id,
                    family.get(Math.floorMod(family.indexOf(type) + (action == FORM ? 1 : -1), family.size())));
            }
            case MOVE, ALL -> {
                if (type == null) return;
                for (int i = 0; i < (action == ALL ? 36 : 1); i++) {
                    int count = (int) Math.min(type.getMaxStackSize(), storage.getAvailable(id, type));
                    if (count <= 0) break;
                    ItemStack offered = Stacks.copy(type, count);
                    if (!mergeItemStack(offered, 0, 36, true)) break;
                    storage.extract(id, type, count - offered.stackSize, false);
                    if (offered.stackSize > 0) break;
                }
            }
            case TAKE, HALF -> {
                if (cursor == null) {
                    if (type == null) return;
                    int n = (int) Math.min(type.getMaxStackSize(), storage.getAvailable(id, type));
                    if (action == HALF) n = (n + 1) / 2;
                    if (n > 0)
                        player.inventory.setItemStack(Stacks.copy(type, (int) storage.extract(id, type, n, false)));
                } else if (action == HALF && slot.isEmpty() && core.has(Upgrade.LOCK)) {
                    storage.lockTo(id, cursor);
                } else {
                    int requested = action == HALF ? 1 : cursor.stackSize;
                    int moved = (int) storage.insert(id, cursor, requested, false);
                    if (moved < requested) moved += (int) storage.insert(cursor, requested - moved, false);
                    cursor.stackSize -= moved;
                    if (cursor.stackSize <= 0) player.inventory.setItemStack(null);
                }
            }
        }
    }
}
