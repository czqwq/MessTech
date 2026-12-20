package com.refinedmods.refinedstorage.legacy.grid;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewItem;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Keeps a single preview alive per open menu, sending only the page currently being inspected. */
final class GridOrders {

    static final int PAGE_SIZE = 4;
    private final GridContainer menu;
    private final RSContext context;
    private final GridStream stream;
    private int lastPreview = -10;
    private int lastPage = -1;
    private int ticket;
    private int id;
    private int amount;
    private PreviewType result;
    private List<PreviewItem> items;

    GridOrders(GridContainer menu, GridStream stream) {
        this.menu = menu;
        this.context = menu.context;
        this.stream = stream;
    }

    private boolean authorized(RSKey target) {
        return !menu.portable && context.node.network != null
            && target != null
            && stream.available(target)
            && context.allows(Permission.CRAFT);
    }

    void preview(RSKey target, NBTTagCompound request) {
        items = null;
        int now = context.player.ticksExisted;
        int quantity = request.getInteger("count");
        if (quantity <= 0 || !authorized(target)) {
            respond("unavailable");
            return;
        }
        if (now - lastPreview < 5) {
            respond("busy");
            return;
        }
        lastPreview = now;
        id = request.getInteger("id");
        amount = quantity;
        ++ticket;
        Preview preview = RSCrafting.preview(context.node, target, amount);
        result = preview.type();
        items = new ArrayList<>(preview.items());
        if (result == PreviewType.CYCLE_DETECTED) {
            for (ResourceAmount output : preview.outputsOfPatternWithCycle()) {
                items.add(new PreviewItem(output.resource(), 0, 0, output.amount()));
            }
        }
        // Show shortages first. Stable ordering preserves the planner's ingredient traversal within groups.
        items.sort((a, b) -> Boolean.compare(b.missing() > 0, a.missing() > 0));
        sendPage(0);
    }

    void page(NBTTagCompound request) {
        if (items == null || request.getInteger("ticket") != ticket || lastPage == context.player.ticksExisted) return;
        if (!authorized(stream.resolve(context.storage(), id))) {
            items = null;
            respond("unavailable");
            return;
        }
        lastPage = context.player.ticksExisted;
        sendPage(request.getInteger("page"));
    }

    void start(NBTTagCompound request) {
        if (items == null || request.getInteger("ticket") != ticket || result != PreviewType.SUCCESS) {
            respond("unavailable");
            return;
        }
        // Consume the ticket before starting. The server plans again against current inventory and recipes.
        items = null;
        RSKey target = stream.resolve(context.storage(), id);
        boolean queued = authorized(target) && RSCrafting.request(context.node, target, amount, context.player);
        respond(queued ? "started" : "unavailable");
    }

    private void respond(String message) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("result", message);
        menu.send("order", tag);
    }

    private void sendPage(int requested) {
        int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(0, Math.min(requested, pages - 1));
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("ticket", ticket);
        tag.setInteger("id", id);
        tag.setInteger("count", amount);
        tag.setInteger("page", page);
        tag.setInteger("pages", pages);
        tag.setString("type", result.name());
        NBTTagList list = new NBTTagList();
        int last = Math.min(items.size(), (page + 1) * PAGE_SIZE);
        for (int i = page * PAGE_SIZE; i < last; ++i) {
            PreviewItem item = items.get(i);
            if (!(item.resource() instanceof RSKey key)) continue;
            NBTTagCompound row = new NBTTagCompound();
            NBTTagCompound data = key.write();
            if (RSContainer.encodedSize(data) <= 64 * 1024) row.setTag("key", data);
            else row.setString("name", key.registryName());
            row.setLong("available", item.available());
            row.setLong("missing", item.missing());
            row.setLong("craft", item.toCraft());
            row.setBoolean("fluid", key.isFluid());
            list.appendTag(row);
        }
        tag.setTag("items", list);
        menu.send("order", tag);
    }
}
