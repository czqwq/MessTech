package com.refinedmods.refinedstorage.legacy.grid;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.matrix.GridMatrix;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.menu.RSMenuSlot;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Physical matrix/disk slots and a separate, server-authoritative view of the network. */
public final class GridContainer extends RSContainer {

    static final int GRID_START = 19;
    static final int DEFAULT_ROWS = 3;
    static final int COLUMNS = 9;
    static final int CELL = 18;

    public final GridMatrix matrix;
    public int offset;
    final boolean portable;
    final boolean editor;
    final boolean monitor;
    final int firstPlayer;
    final GridCatalog catalog = new GridCatalog();
    NBTTagCompound order;
    NBTTagCompound refund;
    String message;
    private final GridStream stream;
    private final GridOrders orders;
    private final GridTasks tasks = new GridTasks();
    private NBTTagCompound previousRefund;

    public GridContainer(RSContext context) {
        super(context);
        portable = RSContent.isPortable(context.id);
        editor = context.id.equals("crafting_grid") || context.id.equals("pattern_grid");
        monitor = context.node.is("storage_monitor") && context.id.equals("grid");
        matrix = new GridMatrix(this);
        if (editor) matrix.addSlots(7, 77, this::addSlotToContainer);
        if (portable) addSlotToContainer(new RSMenuSlot(context, 0, -19, 8));
        firstPlayer = inventorySlots.size();
        addPlayerSlots(8, editor ? 147 : 90);
        stream = new GridStream(context);
        orders = new GridOrders(this, stream);
        if (!context.player.worldObj.isRemote) context.onClose(stream::close);
    }

    boolean localGrid() {
        return !context.handheld && !monitor;
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (context.player.worldObj.isRemote || windowId <= 0 || !context.valid()) return;
        stream.tick(this);
        orders.tick();
        tasks.update(this, stream);
        if (editor) matrix.detectChanges();
        if (!monitor) {
            NBTTagCompound balance = GridTransfers.pending(context.player);
            if (balance != previousRefund) {
                send("refund", balance == null ? new NBTTagCompound() : balance);
                previousRefund = balance;
            }
        }
    }

    @Override
    public void action(EntityPlayer player, String action, NBTTagCompound payload) {
        if (player != context.player || player.worldObj.isRemote || !context.valid()) return;
        if (editor && matrix.action(action, payload)) return;
        if ("redstone".equals(action)) {
            int value = payload.getInteger("mode");
            if (localGrid() && value >= 0 && value <= 2 && context.allows(Permission.CONFIGURE)) {
                context.node.redstone = value;
                context.node.changed();
            }
            return;
        }
        RootStorage storage = context.storage();
        RSKey key = stream.resolve(storage, payload.getInteger("id"));
        switch (action) {
            case "preview" -> orders.preview(key, payload);
            case "page" -> orders.page(payload);
            case "start" -> orders.start(payload);
            default -> {
                if (monitor || storage == null) return;
                GridTransfers transfer = new GridTransfers(this, storage);
                switch (action) {
                    case "store" -> transfer.storeCursor(payload.getBoolean("single"));
                    case "take" -> transfer.take(
                        key,
                        payload.getBoolean("inventory"),
                        payload.getBoolean("half"),
                        payload.getInteger("count"),
                        payload.getBoolean("topUp"));
                    case "fill" -> transfer.fill(key, payload.getBoolean("inventory"), payload.getBoolean("carried"));
                    case "putOne" -> transfer.putOne(key);
                    case "recover" -> transfer.recover();
                    case "slot" -> {
                        int slot = payload.getInteger("slot");
                        if (slot >= firstPlayer && slot < inventorySlots.size()) {
                            transfer.storeSlot(getSlot(slot), payload.getBoolean("single"));
                        }
                    }
                    default -> {
                        return;
                    }
                }
            }
        }
    }

    @Override
    public void receive(String action, NBTTagCompound payload) {
        if (editor && matrix.receive(action, payload)) return;
        switch (action) {
            case "grid" -> catalog.receive(payload);
            case "tasks" -> catalog.tasks(payload);
            case "order" -> order = payload;
            case "notice" -> message = payload.getString("key");
            case "refund" -> refund = payload.hasNoTags() ? null : payload;
            default -> {}
        }
    }

    void notice(String key) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("key", key);
        send("notice", tag);
    }

    boolean depositOnShift(Slot slot) {
        if (slot == null || slot.inventory != context.player.inventory || context.locked(slot)) return false;
        String id = RSContent.id(slot.getStack());
        return !(portable && RSContent.isDisk(id) || context.id.equals("pattern_grid") && id.equals("pattern"));
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (monitor || index < 0 || index >= inventorySlots.size() || player != context.player) return null;
        Slot slot = getSlot(index);
        if (context.locked(slot)) return null;
        if (!depositOnShift(slot)) return super.transferStackInSlot(player, index);
        // Compatibility with inventory handlers that issue ordinary shift-clicks instead of the grid command.
        // Never return the old stack to Container.retrySlotClick after a partial network deposit.
        if (player instanceof EntityPlayerMP server && context.valid()) {
            RootStorage storage = context.storage();
            if (storage != null && new GridTransfers(this, storage).storeSlot(slot, false)) {
                server.sendSlotContents(this, index, slot.getStack());
                context.changed();
            }
        }
        return null;
    }
}
