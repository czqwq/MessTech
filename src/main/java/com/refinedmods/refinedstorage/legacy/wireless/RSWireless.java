package com.refinedmods.refinedstorage.legacy.wireless;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.common.util.FakePlayer;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.power.DefaultEnergyUsage;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/** Network cards extend the graph. Handheld terminals use a local wireless transmitter on that graph. */
public final class RSWireless {

    private static final String CARD = "network_card";
    private static final String LOCATION = "NetworkLocation";
    private static final String KEY = "refinedstorage.wireless.";

    private static int baseRange = DefaultEnergyUsage.WIRELESS_TRANSMITTER_BASE_RANGE;
    private static int rangePerUpgrade = DefaultEnergyUsage.RANGE_UPGRADE_RANGE;
    private static int gridOpen = (int) DefaultEnergyUsage.WIRELESS_GRID_OPEN;
    private static int gridInsert = (int) DefaultEnergyUsage.WIRELESS_GRID_INSERT;
    private static int gridExtract = (int) DefaultEnergyUsage.WIRELESS_GRID_EXTRACT;
    private static int monitorOpen = (int) DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_OPEN;
    private static int monitorCancel = (int) DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_CANCEL;
    private static int monitorCancelAll = (int) DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_CANCEL_ALL;

    private RSWireless() {}

    /** Upstream WirelessTransmitterEntry, UpgradeEntry and handheld action costs. All checks run on the server. */
    public static void configure(Configuration config) {
        baseRange = config.getInt(
            "baseRange",
            "wirelesstransmitter",
            DefaultEnergyUsage.WIRELESS_TRANSMITTER_BASE_RANGE,
            0,
            Integer.MAX_VALUE,
            "Wireless Transmitter range in blocks before upgrades.");
        rangePerUpgrade = config.getInt(
            "rangeUpgradeRange",
            "upgrade",
            DefaultEnergyUsage.RANGE_UPGRADE_RANGE,
            0,
            Integer.MAX_VALUE,
            "Additional range in blocks for each Range Upgrade.");
        gridOpen = cost(config, "wirelessgrid", "openEnergyUsage", DefaultEnergyUsage.WIRELESS_GRID_OPEN);
        gridInsert = cost(config, "wirelessgrid", "insertEnergyUsage", DefaultEnergyUsage.WIRELESS_GRID_INSERT);
        gridExtract = cost(config, "wirelessgrid", "extractEnergyUsage", DefaultEnergyUsage.WIRELESS_GRID_EXTRACT);
        monitorOpen = cost(
            config,
            "wirelessautocraftingmonitor",
            "openEnergyUsage",
            DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_OPEN);
        monitorCancel = cost(
            config,
            "wirelessautocraftingmonitor",
            "cancelEnergyUsage",
            DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_CANCEL);
        monitorCancelAll = cost(
            config,
            "wirelessautocraftingmonitor",
            "cancelAllEnergyUsage",
            DefaultEnergyUsage.WIRELESS_AUTOCRAFTING_MONITOR_CANCEL_ALL);
    }

    private static int cost(Configuration config, String category, String key, long value) {
        return config.getInt(key, category, (int) value, 0, Integer.MAX_VALUE, "RF per successful action.");
    }

    public static int gridCost(boolean insert) {
        return insert ? gridInsert : gridExtract;
    }

    public static int openCost(boolean monitor) {
        return monitor ? monitorOpen : gridOpen;
    }

    public static int cancelCost(boolean all) {
        return all ? monitorCancelAll : monitorCancel;
    }

    private static WirelessLink location(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()
            || !stack.getTagCompound()
                .hasKey(LOCATION, NBT.TAG_COMPOUND)) {
            return null;
        }
        String id = RSContent.id(stack);
        boolean card = CARD.equals(id);
        if (!card && !RSContent.isWireless(id)) return null;
        return WirelessLink.read(
            stack.getTagCompound()
                .getCompoundTag(LOCATION),
            card);
    }

    /** Safe for icons and slot validation. A saved address does not require the target to be loaded. */
    public static boolean bound(ItemStack stack) {
        return location(stack) != null;
    }

    private static boolean held(EntityPlayer player, ItemStack stack) {
        return inSlot(player, stack, player.inventory.currentItem);
    }

    private static boolean inSlot(EntityPlayer player, ItemStack stack, int slot) {
        return stack != null && stack.stackSize == 1
            && !(player instanceof FakePlayer)
            && player.isEntityAlive()
            && slot >= 0
            && slot < player.inventory.mainInventory.length
            && player.inventory.mainInventory[slot] == stack;
    }

    public static boolean bind(RSNode node, EntityPlayer player, ItemStack stack) {
        String id = RSContent.id(stack);
        boolean card = CARD.equals(id);
        if (node == null || RSContent.isPortable(node.id)
            || (card ? !node.is("network_receiver") : !RSContent.isWireless(id))) return false;
        World world = player.worldObj;
        if (world.isRemote) return true;
        if (!held(player, stack) || node.getWorldObj() != world
            || RSNode.at(world, node.xCoord, node.yCoord, node.zCoord) != node) {
            return true;
        }
        boolean allowed = card ? node.allows(player, Permission.BUILD)
            : RSAccess.allowsPlayerNetwork(node.network, player, Permission.OPEN);
        if (!allowed) {
            player.addChatMessage(new ChatComponentTranslation(KEY + "denied"));
            return true;
        }
        WirelessLink link = WirelessLink.create(
            node.data,
            world.provider.dimensionId,
            node.xCoord,
            node.yCoord,
            node.zCoord,
            card ? player.getUniqueID() : null);
        node.markDirty();
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setTag(LOCATION, link.write());
        player.inventory.markDirty();
        player.addChatMessage(
            new ChatComponentTranslation(KEY + "bound", link.dimension(), link.x(), link.y(), link.z()));
        return true;
    }

    public static boolean clear(ItemStack stack, EntityPlayer player) {
        String id = RSContent.id(stack);
        if (!player.isSneaking() || (!CARD.equals(id) && !RSContent.isWireless(id))) return false;
        if (player.worldObj.isRemote || !held(player, stack)) return true;
        // Keep the handheld's battery, custom name, and any other mod's stack data.
        if (stack.hasTagCompound()) {
            stack.getTagCompound()
                .removeTag(LOCATION);
            if (stack.getTagCompound()
                .hasNoTags()) stack.setTagCompound(null);
            player.inventory.markDirty();
        }
        player.addChatMessage(new ChatComponentTranslation(KEY + "unbound"));
        return true;
    }

    private static RSNode resolve(WirelessLink link) {
        if (link == null) return null;
        // DimensionManager.getWorld returns a loaded world only. worldServerForDimension can initialize one.
        World world = DimensionManager.getWorld(link.dimension());
        // RSNode.at also rejects absent chunks before performing the tile lookup.
        RSNode node = RSNode.at(world, link.x(), link.y(), link.z());
        return node != null && link.matches(node.data) ? node : null;
    }

    /** Server graph lookup, including cross-dimension links. Power and direction are evaluated by RSNetworks. */
    public static RSNode receiver(RSNode transmitter) {
        if (transmitter == null || !transmitter.is("network_transmitter")
            || transmitter.network == null
            || transmitter.isInvalid()
            || transmitter.getWorldObj() == null
            || transmitter.getWorldObj().isRemote) {
            return null;
        }
        ItemStack card = transmitter.getStackInSlot(0);
        if (!CARD.equals(RSContent.id(card)) || card.stackSize != 1) return null;
        WirelessLink link = location(card);
        RSNode receiver = resolve(link);
        if (receiver == null || !receiver.is("network_receiver") || receiver.network == null) return null;
        // Check the union of both security policies before joining. Checking just the opposite endpoint could
        // pass here, fail once merged, and reconnect every tick. Owners do not need to be online.
        if (!canJoin(transmitter, receiver, transmitter.owner)) return null;
        if (!Objects.equals(transmitter.owner, receiver.owner) && !canJoin(transmitter, receiver, receiver.owner)) {
            return null;
        }
        if (!link.binder()
            .equals(transmitter.owner)
            && !link.binder()
                .equals(receiver.owner)
            && !canJoin(transmitter, receiver, link.binder())) return null;
        return receiver;
    }

    private static boolean canJoin(RSNode source, RSNode destination, UUID actor) {
        return RSAccess.allowsNetwork(source.network, actor, Permission.BUILD) && (source.network == destination.network
            || RSAccess.allowsNetwork(destination.network, actor, Permission.BUILD));
    }

    /** Server-side only. The player's world can differ from the dimension containing the bound node. */
    public static RSNode anchor(ItemStack stack) {
        return RSContent.isWireless(RSContent.id(stack)) ? resolve(location(stack)) : null;
    }

    public static int range(RSNode transmitter) {
        return range(
            baseRange,
            rangePerUpgrade,
            transmitter.upgrades("range_upgrade"),
            transmitter.upgrades("creative_range_upgrade") > 0);
    }

    static int range(int base, int increment, int upgrades, boolean creative) {
        if (creative) return Integer.MAX_VALUE;
        return (int) Math.min(Integer.MAX_VALUE, base + (long) upgrades * increment);
    }

    static boolean covers(int radius, double squaredDistance) {
        // Widen before squaring so the creative range does not wrap in integer arithmetic.
        return squaredDistance >= 0 && squaredDistance <= (double) radius * radius;
    }

    private static boolean online(RSNode anchor) {
        // The bound block only identifies the network. Redstone can disable its own function while another
        // transmitter on that network still provides wireless access (NetworkItemContextImpl.resolveNetwork).
        return anchor != null && !anchor.isInvalid() && anchor.network != null && anchor.network.online();
    }

    private static String connectionIssue(RSNode anchor, EntityPlayer player) {
        if (!online(anchor)) return "offline";
        if (!RSAccess.allowsPlayerNetwork(anchor.network, player, Permission.OPEN)) return "denied";
        return transmitterInRange(anchor, player) == null ? "out_of_range" : null;
    }

    /**
     * Resolve the live node for actions which need a powered source. The enclosing menu checks the slot
     * and the action-specific permission, while this lookup enforces network identity, OPEN and coverage.
     */
    public static RSNode accessPoint(RSNode anchor, EntityPlayer player) {
        if (player == null || player.worldObj.isRemote
            || !online(anchor)
            || !RSAccess.allowsPlayerNetwork(anchor.network, player, Permission.OPEN)) return null;
        return transmitterInRange(anchor, player);
    }

    private static RSNode transmitterInRange(RSNode anchor, EntityPlayer player) {
        for (RSNode transmitter : anchor.network.wirelessTransmitters()) {
            if (transmitter.getWorldObj() != player.worldObj || transmitter.network != anchor.network
                || !transmitter.online()) continue;
            // Upstream WirelessTransmitterNetworkNodeContainer measures to the block coordinates, inclusively.
            double distance = player.getDistanceSq(transmitter.xCoord, transmitter.yCoord, transmitter.zCoord);
            if (covers(range(transmitter), distance)
                && RSNode.at(player.worldObj, transmitter.xCoord, transmitter.yCoord, transmitter.zCoord) == transmitter
                && transmitter.enabled()) {
                return transmitter;
            }
        }
        return null;
    }

    /** Menu validation rechecks reach after movement, topology changes, inventory changes and card revocation. */
    public static boolean valid(RSNode anchor, EntityPlayer player, ItemStack stack) {
        return valid(anchor, player, stack, player.inventory.currentItem);
    }

    /** A keybind can reference a specific main-inventory slot without changing the selected hotbar item. */
    public static boolean valid(RSNode anchor, EntityPlayer player, ItemStack stack, int slot) {
        return !player.worldObj.isRemote && anchor != null
            && inSlot(player, stack, slot)
            && anchor(stack) == anchor
            && accessPoint(anchor, player) != null;
    }

    public static boolean open(EntityPlayer player, ItemStack stack) {
        if (clear(stack, player)) return true;
        if (!RSContent.isWireless(RSContent.id(stack))) return false;
        if (player.worldObj.isRemote || !held(player, stack)) return true;
        open(player, stack, -1);
        return true;
    }

    static void open(EntityPlayer player, ItemStack stack, int shortcutSlot) {
        String id = RSContent.id(stack);
        if (shortcutSlot >= 0 && !inSlot(player, stack, shortcutSlot)) return;
        WirelessLink link = location(stack);
        RSNode anchor = resolve(link);
        String issue = link == null ? "bind_device" : connectionIssue(anchor, player);
        int cost = openCost(id.endsWith("wireless_autocrafting_monitor"));
        if (issue != null) {
            player.addChatMessage(new ChatComponentTranslation(KEY + issue));
        } else if (!RSEnergy.use(stack, cost, true)) {
            player.addChatMessage(new ChatComponentTranslation(KEY + "empty"));
        } else if (shortcutSlot < 0 ? RSMenu.openWireless(player, anchor)
            : RSMenu.openWireless(player, anchor, shortcutSlot)) {
                RSEnergy.use(stack, cost, false);
                player.inventory.markDirty();
            }
    }

    public static void tooltip(ItemStack stack, List<String> lines) {
        String id = RSContent.id(stack);
        boolean card = CARD.equals(id);
        if (!card && !RSContent.isWireless(id)) return;
        WirelessLink link = location(stack);
        if (link == null) {
            lines.add(EnumChatFormatting.RED + StatCollector.translateToLocal(KEY + "unbound"));
            lines.add(
                EnumChatFormatting.GRAY + StatCollector.translateToLocal(KEY + (card ? "bind_card" : "bind_device")));
        } else {
            lines.add(
                EnumChatFormatting.GRAY + StatCollector
                    .translateToLocalFormatted(KEY + "bound", link.dimension(), link.x(), link.y(), link.z()));
            lines.add(
                EnumChatFormatting.GRAY + StatCollector.translateToLocal(KEY + (card ? "use_card" : "use_device")));
            lines.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal(KEY + "clear"));
        }
    }
}
