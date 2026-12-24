package com.refinedmods.refinedstorage.legacy.grid;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewItem;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewType;
import com.refinedmods.refinedstorage.api.autocrafting.preview.TreePreview;
import com.refinedmods.refinedstorage.api.resource.ResourceAmount;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

/** Keeps a single preview alive per open menu, sending only the page currently being inspected. */
final class GridOrders {

    static final int PAGE_SIZE = 4;
    private final GridContainer menu;
    private final RSContext context;
    private final GridStream stream;
    private int lastPreview = -10;
    private int lastMaximum = -10;
    private int lastPage = -1;
    private int ticket;
    private int id;
    private int amount;
    private int sequence;
    private int lastProbe = -1;
    private GridMaximum maximum;
    private PreviewType result;
    private List<GridPreviewRow> items;
    private boolean tree;

    GridOrders(GridContainer menu, GridStream stream) {
        this.menu = menu;
        this.context = menu.context;
        this.stream = stream;
    }

    private RSNode authorizedAnchor(RSKey target) {
        if (menu.portable || context.node.network == null
            || !stream.available(target)
            || !context.allows(Permission.CRAFT)) return null;
        // The bound transmitter can be disabled while another online transmitter on this network covers us.
        return context.wireless ? RSWireless.accessPoint(context.node, context.player) : context.node;
    }

    void preview(RSKey target, NBTTagCompound request) {
        if (request.getBoolean("cancel")) {
            if (request.getInteger("seq") == sequence) maximum = null;
            return;
        }
        sequence = request.getInteger("seq");
        maximum = null;
        items = null;
        int now = context.player.ticksExisted;
        int quantity = request.getInteger("count");
        boolean max = request.getBoolean("max");
        RSNode anchor = authorizedAnchor(target);
        if ((!max && quantity <= 0) || anchor == null) {
            respond("unavailable");
            return;
        }
        if (now - (max ? lastMaximum : lastPreview) < 5) {
            respond("busy");
            return;
        }
        id = request.getInteger("id");
        if (max) {
            lastMaximum = now;
            maximum = new GridMaximum();
            return;
        }
        lastPreview = now;
        amount = quantity;
        ++ticket;
        tree = request.getBoolean("tree");
        if (tree) {
            TreePreview preview = RSCrafting.tree(anchor, target, amount);
            result = preview.type();
            items = GridPreviewRow.tree(preview.rootNode());
            appendCycle(preview.outputsOfPatternWithCycle());
        } else {
            Preview preview = RSCrafting.preview(anchor, target, amount);
            result = preview.type();
            items = new ArrayList<>(
                preview.items()
                    .size());
            for (PreviewItem item : preview.items()) items.add(new GridPreviewRow(item, 0, 0));
            appendCycle(preview.outputsOfPatternWithCycle());
            // A stable sort preserves traversal order within groups. Never rearrange a dependency tree.
            items.sort(
                (a, b) -> Boolean.compare(
                    b.item()
                        .missing() > 0,
                    a.item()
                        .missing() > 0));
        }
        sendPage(0);
    }

    private void appendCycle(List<ResourceAmount> outputs) {
        if (result != PreviewType.CYCLE_DETECTED) return;
        for (ResourceAmount output : outputs) {
            items.add(new GridPreviewRow(new PreviewItem(output.resource(), 0, 0, output.amount()), 0, 0));
        }
    }

    /** Keep Forge interactions on the server thread. A complex preview gets a tick of its own. */
    void tick() {
        if (maximum == null || lastProbe == context.player.ticksExisted) return;
        lastProbe = context.player.ticksExisted;
        RSKey target = stream.resolve(context.storage(), id);
        RSNode anchor = authorizedAnchor(target);
        if (anchor == null) {
            maximum = null;
            respond("unavailable");
            return;
        }
        long start = System.nanoTime();
        for (int i = 0; i < 4; ++i) {
            PreviewType type = RSCrafting.preview(anchor, target, maximum.candidate())
                .type();
            if (type != PreviewType.SUCCESS && type != PreviewType.MISSING_RESOURCES && type != PreviewType.OVERFLOW) {
                maximum = null;
                respond(
                    "plan." + type.name()
                        .toLowerCase(java.util.Locale.ROOT));
                return;
            }
            if (maximum.advance(type == PreviewType.SUCCESS)) {
                NBTTagCompound tag = new NBTTagCompound();
                tag.setInteger("seq", sequence);
                tag.setInteger("max", maximum.available());
                maximum = null;
                menu.send("order", tag);
                return;
            }
            if (System.nanoTime() - start >= 1_000_000L) return;
        }
    }

    void page(NBTTagCompound request) {
        if (items == null || request.getInteger("ticket") != ticket
            || sequence != request.getInteger("seq")
            || lastPage == context.player.ticksExisted) return;
        if (authorizedAnchor(stream.resolve(context.storage(), id)) == null) {
            items = null;
            respond("unavailable");
            return;
        }
        lastPage = context.player.ticksExisted;
        sendPage(request.getInteger("page"));
    }

    void start(NBTTagCompound request) {
        if (request.getInteger("seq") != sequence) return;
        if (items == null || request.getInteger("ticket") != ticket || result != PreviewType.SUCCESS) {
            respond("unavailable");
            return;
        }
        // Consume the ticket before starting. The server plans again against current inventory and recipes.
        items = null;
        RSKey target = stream.resolve(context.storage(), id);
        RSNode anchor = authorizedAnchor(target);
        boolean queued = anchor != null
            && RSCrafting.request(anchor, target, amount, context.player, request.getBoolean("notify"));
        respond(queued ? "started" : "unavailable");
    }

    private void respond(String message) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("seq", sequence);
        tag.setString("result", message);
        menu.send("order", tag);
    }

    private void sendPage(int requested) {
        int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.max(0, Math.min(requested, pages - 1));
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("seq", sequence);
        tag.setInteger("ticket", ticket);
        tag.setInteger("id", id);
        tag.setInteger("count", amount);
        tag.setInteger("page", page);
        tag.setInteger("pages", pages);
        tag.setBoolean("tree", tree);
        tag.setString("type", result.name());
        NBTTagList list = new NBTTagList();
        int last = Math.min(items.size(), (page + 1) * PAGE_SIZE);
        for (int i = page * PAGE_SIZE; i < last; ++i) {
            GridPreviewRow source = items.get(i);
            PreviewItem item = source.item();
            if (!(item.resource() instanceof RSKey key)) continue;
            NBTTagCompound row = new NBTTagCompound();
            if (tree) {
                row.setInteger("depth", source.depth());
                row.setInteger("parent", source.parent());
                row.setInteger("index", i + 1);
            }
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
