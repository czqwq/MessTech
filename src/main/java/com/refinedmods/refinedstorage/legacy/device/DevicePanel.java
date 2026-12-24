package com.refinedmods.refinedstorage.legacy.device;

import static com.refinedmods.refinedstorage.legacy.device.DeviceLayout.LEFT;
import static com.refinedmods.refinedstorage.legacy.device.DeviceScreen.hit;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.compact;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.number;
import static com.refinedmods.refinedstorage.legacy.device.DeviceText.tr;
import static net.minecraft.client.gui.Gui.drawRect;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class DevicePanel {

    private static final int TEXT = 0x404040;
    private static final int BLUE = 0x12586F;
    private static final int ERROR = 0x9C3029;
    private static final int DEVICES_PER_PAGE = 6;

    private final DeviceScreen screen;
    private final DeviceContainer menu;
    private final RSNode node;
    private NBTTagCompound info;
    private int page;
    private int pages = 1;

    DevicePanel(DeviceScreen screen, DeviceContainer menu) {
        this.screen = screen;
        this.menu = menu;
        this.node = menu.node;
    }

    void draw() {
        info = menu.details;
        boolean online = info.getBoolean("online");
        boolean blocked = !info.getBoolean("enabled");
        int color = online ? 0xFF31D1E2 : blocked ? 0xFFB89C5A : 0xFFEA6554;
        drawRect(LEFT + 161, 6, LEFT + 169, 14, 0xFF555555);
        drawRect(LEFT + 162, 7, LEFT + 168, 13, color);
        if (screen.over(LEFT + 160, 5, 10, 10)) {
            screen.tip(tr(online ? "online" : blocked ? "disabled" : "offline"));
            if (!menu.editable) screen.tip("§c" + tr("readOnly"));
            if (node.is("autocrafter")) screen.tip(tr("deviceUsage", number(info.getLong("cost"))));
            if (menu.layout == DeviceLayout.FILTER && node.is("external_storage")) {
                screen.tip(tr("amount.item", number(info.getLong("items"))));
                screen.tip(tr("amount.fluid", number(info.getLong("fluids"))));
            }
        }
        long cost = info.getLong(menu.layout == DeviceLayout.CONTROLLER ? "usage" : "cost");
        int inventoryLabel = menu.layout.inventoryY() - 12;
        if (cost > 0 && !node.is("autocrafter")) screen.text(tr("cost", compact(cost)), 108, inventoryLabel, 61, BLUE);
        if (!node.is("autocrafter") && screen.over(LEFT + 108, inventoryLabel, 61, 10)) {
            screen.tip(tr(menu.layout == DeviceLayout.CONTROLLER ? "usage" : "deviceUsage", number(cost)));
        }
        switch (menu.layout) {
            case CONTROLLER -> controller();
            case DRIVE, STORAGE -> storage();
            case TRANSFER -> transfer();
            case INTERFACE -> {
                screen.text(tr("output"), 8, 53, 160, TEXT);
                screen.text(tr("input"), 8, 85, 160, TEXT);
            }
            case WIRELESS -> wireless(online);
            case LINK -> link();
            case SINGLE -> single();
            case STATUS -> screen.text(tr(online ? "online" : "offline"), 8, 24, 156, TEXT);
            case UPGRADED -> {
                if (node.is("autocrafter")) crafter();
            }
            default -> {}
        }
    }

    private void controller() {
        long energy = info.getLong("energy");
        long capacity = info.getLong("capacity");
        progress(80, 20, capacity == Long.MAX_VALUE ? 1 : ratio(energy, capacity));
        if (screen.over(LEFT + 79, 19, 18, 72)) {
            screen.tip(tr("energy", limit(energy), limit(capacity)));
            screen.tip(tr("pooled", limit(info.getLong("pooled")), limit(info.getLong("pooledCapacity"))));
            screen.tip(tr("usage", number(info.getLong("usage"))));
            screen.tip(tr("nodes", number(info.getInteger("nodes"))));
        }
        NBTTagList groups = info.getTagList("devices", NBT.TAG_COMPOUND);
        pages = Math.max(1, (groups.tagCount() + DEVICES_PER_PAGE - 1) / DEVICES_PER_PAGE);
        if (page >= pages) page = 0;
        for (int i = 0; i < DEVICES_PER_PAGE; i++) {
            int index = page * DEVICES_PER_PAGE + i;
            if (index >= groups.tagCount()) break;
            NBTTagCompound data = groups.getCompoundTagAt(index);
            String id = data.getString("id");
            if (RSContent.item(id) == null) continue;
            int x = i < 3 ? 8 : 104;
            int y = 21 + i % 3 * 20;
            ItemStack stack = RSContent.stack(id, 1);
            screen.renderStack(stack, LEFT + x, y);
            screen.text("×" + compact(data.getInteger("count")), x + 19, y + 4, 45, TEXT);
            if (screen.over(LEFT + x, y - 1, 66, 19)) {
                screen.tip(stack.getDisplayName());
                screen.tip(tr("nodes", number(data.getInteger("count"))));
                screen.tip(tr("deviceUsage", number(data.getLong("cost"))));
                if (pages > 1) screen.tip("§7" + tr("page.help"));
            }
        }
        screen.text(tr("nodes", compact(info.getInteger("nodes"))), 8, 82, 68, TEXT);
        if (pages > 1) screen.text("< " + (page + 1) + "/" + pages + " >", 105, 82, 64, BLUE);
    }

    private void storage() {
        boolean drive = menu.layout == DeviceLayout.DRIVE;
        long itemMax = info.getLong("itemsMax");
        long fluidMax = info.getLong("fluidsMax");
        long items = info.getLong("items");
        long fluids = info.getLong("fluids");
        if (drive) screen.text(tr("disks"), 60, 42, 105, TEXT);
        int bar = drive ? 99 : 80;
        // Never add items to millibuckets. Show separate fill levels when a drive has both disk types.
        if (itemMax > 0 && fluidMax > 0) {
            progress(bar, 54, 7, ratio(items, itemMax));
            progress(bar + 9, 54, 7, ratio(fluids, fluidMax));
        } else {
            progress(bar, 54, itemMax > 0 ? ratio(items, itemMax) : ratio(fluids, fluidMax));
        }
        if (itemMax > 0) {
            screen.sprite(45, LEFT + 10, 56);
            screen.text(compact(items), 10, 76, 47, TEXT);
            screen.text("/" + shortLimit(itemMax), 10, 87, 47, BLUE);
        }
        if (fluidMax > 0) {
            screen.sprite(46, LEFT + 121, 56);
            screen.text(compact(fluids), 121, 76, 47, TEXT);
            screen.text("/" + shortLimit(fluidMax), 121, 87, 47, BLUE);
        }
        if (screen.over(LEFT + bar - 1, 53, 18, 72) || screen.over(LEFT + 8, 54, 49, 48)
            || screen.over(LEFT + 119, 54, 49, 48)) {
            capacityTooltip(itemMax, fluidMax);
            if (info.getBoolean("inactive") || info.getInteger("inactiveMask") != 0) {
                screen.tip("§c" + tr("disk.inactive"));
            }
        }
        if (drive) inactiveDisks();
    }

    private void inactiveDisks() {
        int mask = info.getInteger("inactiveMask");
        for (int i = 0; i < node.slots(); i++) {
            if ((mask & (1 << i)) == 0) continue;
            int x = menu.layout.slotX(i);
            int y = menu.layout.slotY(i);
            screen.indicator(x, y, 0xFFED4A30);
        }
    }

    private void capacityTooltip(long itemMax, long fluidMax) {
        if (itemMax == 0 && fluidMax == 0) screen.tip(tr("disk.none"));
        if (itemMax > 0) screen.tip(tr("used.item", number(info.getLong("items")), limit(itemMax)));
        if (fluidMax > 0) screen.tip(tr("used.fluid", number(info.getLong("fluids")), limit(fluidMax)));
    }

    private void transfer() {
        inactiveDisks();
        screen.text(tr("disk.in"), 10, 43, 76, TEXT);
        screen.text(tr("disk.out"), 103, 43, 65, TEXT);
        if (screen.over(LEFT + 70, 67, 36, 34)) {
            screen.tip(tr("transfer." + node.config.getInteger("mode")));
            capacityTooltip(info.getLong("itemsMax"), info.getLong("fluidsMax"));
            if (info.getInteger("inactiveMask") != 0) screen.tip("§c" + tr("disk.inactive"));
        }
    }

    private void wireless(boolean active) {
        int frame = active ? (int) (Minecraft.getSystemTime() / 320 % 3) + 1 : 0;
        int height = switch (frame) {
            case 0 -> 4;
            case 1 -> 6;
            case 2 -> 10;
            default -> 12;
        };
        screen.bind(DeviceScreen.CONTROLS);
        screen.drawTexturedModalRect(LEFT + 8, 34 - height, frame * 32, 106, 20, height);
        int range = info.getInteger("range");
        String distance = range == Integer.MAX_VALUE ? tr("unlimited") : tr("range", number(range));
        screen.text(active ? distance : tr("offline"), 32, 25, 136, TEXT);
        if (!active && screen.over(LEFT + 8, 20, 160, 16)) screen.tip(distance);
    }

    private void link() {
        if (!info.getBoolean("card")) screen.text(tr("link.card"), 29, 24, 139, TEXT);
        else if (!info.getBoolean("linked")) screen.text(tr("link.error"), 29, 24, 139, ERROR);
        else if (info.hasKey("distance")) screen.text(tr("range", number(info.getLong("distance"))), 29, 24, 139, BLUE);
        else screen.text(tr("link.dimension", info.getInteger("dimension")), 29, 24, 139, BLUE);
    }

    private void single() {
        screen.text(compact(info.getLong("display")), 10, 24, 66, BLUE);
        if (screen.over(LEFT + 8, 19, 68, 18)) {
            screen.tip(number(info.getLong("display")));
        }
        if (node.is("detector")) {
            String threshold = DeviceText.compare(node.config.getInteger("mode")) + " " + compact(node.amounts[0]);
            screen.text(threshold, 103, 24, 65, info.getBoolean("signal") ? ERROR : TEXT);
            if (screen.over(LEFT + 102, 19, 66, 18))
                screen.tip(tr(info.getBoolean("signal") ? "signal.on" : "signal.off"));
        }
    }

    private void crafter() {
        boolean locked = info.getBoolean("locked");
        if (locked) screen.text(tr(manualUnlock() ? "unlock" : "locked"), 80, 42, 88, ERROR);
        else if (info.getBoolean("busy")) screen.text(tr("working"), 80, 42, 88, BLUE);
    }

    private boolean manualUnlock() {
        int lock = node.config.getInteger("lock");
        return menu.editable && menu.details.getBoolean("head")
            && menu.details.getBoolean("online")
            && (lock == 1 || lock == 3)
            && menu.details.getBoolean("locked");
    }

    private static String limit(long maximum) {
        return maximum == Long.MAX_VALUE ? tr("unlimited") : number(maximum);
    }

    private static String shortLimit(long maximum) {
        return maximum == Long.MAX_VALUE ? "∞" : compact(maximum);
    }

    private static double ratio(long stored, long capacity) {
        return capacity <= 0 || capacity == Long.MAX_VALUE ? 0 : Math.min(1, (double) stored / capacity);
    }

    private void progress(int x, int y, double value) {
        progress(x, y, 16, value);
    }

    private void progress(int x, int y, int width, double value) {
        int height = (int) Math.ceil(70 * value);
        if (height <= 0) return;
        screen.bind(DeviceScreen.CONTROLS);
        screen.drawTexturedModalRect(LEFT + x, y + 70 - height, 228, 70 - height, width, height);
    }

    boolean click(int x, int y, int button) {
        if (menu.layout == DeviceLayout.CONTROLLER && hit(x, y, LEFT + 102, 80, 66, 12) && pages > 1) {
            page = Math.floorMod(page + (x < LEFT + 123 || button == 1 ? -1 : 1), pages);
            return true;
        }
        if (node.is("autocrafter") && manualUnlock() && hit(x, y, LEFT + 80, 40, 88, 12)) {
            menu.send("unlock");
            return true;
        }
        return false;
    }

    void scroll(int x, int y, int delta) {
        if (pages > 1 && hit(x, y, LEFT + 6, 18, 164, 74)) page = Math.floorMod(page - delta, pages);
    }
}
