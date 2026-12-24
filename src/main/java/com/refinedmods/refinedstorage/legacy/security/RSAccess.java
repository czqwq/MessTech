package com.refinedmods.refinedstorage.legacy.security;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.ServerConfigurationManager;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.network.RSNetwork;
import com.refinedmods.refinedstorage.legacy.network.RSNetworks;
import com.refinedmods.refinedstorage.legacy.relay.RSRelay;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Forge-side actor binding and security manager inventory adapter. Only server-side decisions are authoritative. */
public final class RSAccess {

    public static final int GUI_CARD = 27;
    private static final Map<RSNetwork, Snapshot> POLICIES = new WeakHashMap<>();

    public enum Permission implements com.refinedmods.refinedstorage.api.network.security.Permission {

        OPEN(1, "open"),
        INSERT(2, "insert"),
        EXTRACT(4, "extract"),
        CRAFT(8, "craft"),
        CANCEL(16, "cancel"),
        CONFIGURE(32, "configure"),
        BUILD(64, "build"),
        SECURITY(128, "security");

        final int bit;
        final String key;

        Permission(int bit, String name) {
            this.bit = bit;
            this.key = "refinedstorage.security.permission." + name;
        }
    }

    private RSAccess() {}

    public static void register() {
        MinecraftForge.EVENT_BUS.register(new SecurityEvents());
    }

    public static void clear() {
        POLICIES.clear();
        SecurityHistory.clear();
    }

    public static void assigned(RSNetwork network) {
        POLICIES.remove(network);
        SecurityHistory.update(network, false);
    }

    public static void relayed(RSNetwork network) {
        SecurityHistory.update(network, true);
    }

    /** Persist only accepted routes. A wireless candidate can be revoked during the same graph rebuild. */
    public static void commit() {
        SecurityHistory.commit();
    }

    public static void changed(RSNode manager) {
        if (manager.network == null || manager.owner == null || !manager.is("security_manager")) return;
        POLICIES.remove(manager.network);
        SecurityData data = SecurityData.get(manager.getWorldObj());
        if (data != null) data.update(manager);
    }

    /** Physical break only. An unload, temporary wireless outage or redstone change does not erase the policy. */
    public static void broken(RSNode manager) {
        if (manager == null || !manager.is("security_manager")) return;
        SecurityData data = SecurityData.get(manager.getWorldObj());
        if (data != null) data.remove(manager);
    }

    public static boolean validCard(ItemStack stack, boolean fallback) {
        return SecurityCards.card(stack) && SecurityCards.fallback(stack) == fallback
            && (fallback || SecurityCards.player(stack) != null);
    }

    public static boolean allows(RSNode node, EntityPlayer player, Permission permission) {
        if (node == null || player == null || permission == null || node.isInvalid()) return false;
        if (player.worldObj.isRemote) return true;
        UUID actor = actor(player);
        if (node.is("security_manager") && canManageOwnDevice(node.owner, actor, permission)) return true;
        return authorizes(node, actor, permission) || operator(player);
    }

    private static UUID actor(EntityPlayer player) {
        return player instanceof FakePlayer ? null : player.getUniqueID();
    }

    private static boolean operator(EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP) || player instanceof FakePlayer) return false;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return false;
        ServerConfigurationManager players = server.getConfigurationManager();
        if (players == null || player.getGameProfile()
            .getId() == null
            || !players.func_152596_g(player.getGameProfile())
            || !players.playerEntityList.contains(player)) return false;
        // Vanilla's command permission check also accepts every LAN guest when commands are shared.
        return (server.isSinglePlayer() && player.getCommandSenderName()
            .equalsIgnoreCase(server.getServerOwner())) || players.func_152603_m()
                .func_152683_b(player.getGameProfile()) != null;
    }

    /** Recovery applies only to the manager being edited, never to devices sharing its network. */
    static boolean canManageOwnDevice(UUID owner, UUID actor, Permission permission) {
        return actor != null && actor.equals(owner)
            && (permission == Permission.OPEN || permission == Permission.SECURITY
                || permission == Permission.BUILD
                || permission == Permission.CONFIGURE);
    }

    /** A player acting directly may be an operator. Equipment with a recorded owner never inherits OP. */
    public static boolean allowsPlayerNetwork(RSNetwork network, EntityPlayer player, Permission permission) {
        if (network == null || player == null || permission == null) return false;
        return player.worldObj.isRemote || allowsNetwork(network, actor(player), permission) || operator(player);
    }

    /** Also used by devices acting on another network for an offline owner. Never resolves a player by username. */
    public static boolean authorizes(RSNode node, UUID actor, Permission permission) {
        if (node == null || permission == null || node.isInvalid()) return false;
        if (node.network == null) return RSContent.isPortable(node.id);
        if (!allowsNetwork(node.network, actor, permission)) return false;
        if (node.is("security_manager") && (permission == Permission.OPEN || permission == Permission.BUILD
            || permission == Permission.CONFIGURE)) {
            return allowsNetwork(node.network, actor, Permission.SECURITY);
        }
        return true;
    }

    /** Wireless anchors grant access to the network itself, never a manager's local recovery privileges. */
    public static boolean allowsNetwork(RSNetwork network, UUID actor, Permission permission) {
        if (network == null || permission == null) return false;
        if (!local(network, actor, permission)) return false;
        for (RSNetwork source : RSRelay.securityInputs(network)) {
            if (!local(source, actor, permission)) return false;
        }
        return true;
    }

    private static boolean local(RSNetwork network, UUID actor, Permission permission) {
        List<SecurityData.Account> detached = SecurityHistory.detachedAccounts(network);
        if (detached == null) return false;
        Collection<RSNode> managers = network.securityManagers();
        if (managers.isEmpty() && detached.isEmpty()) return true;
        if (actor == null) return false;
        Snapshot snapshot = POLICIES.get(network);
        if (snapshot == null || !snapshot.current(managers, detached)) {
            snapshot = new Snapshot(managers, detached);
            POLICIES.put(network, snapshot);
        }
        return snapshot.policies.allows(actor, permission);
    }

    public static boolean secured(RSNode node) {
        if (node == null || node.isInvalid()) return true;
        if (node.network == null) return !RSContent.isPortable(node.id);
        if (protectedLocally(node.network)) return true;
        for (RSNetwork source : RSRelay.securityInputs(node.network)) {
            if (protectedLocally(source)) return true;
        }
        return false;
    }

    public static boolean protectedLocally(RSNetwork network) {
        return !network.securityManagers()
            .isEmpty() || SecurityHistory.guarded(network);
    }

    /** Called with the proposed facing and dye already applied, before committing a placement or reconfiguration. */
    public static boolean canConnect(RSNode node, EntityPlayer player) {
        if (node == null || player == null || node.isInvalid()) return false;
        if (player.worldObj.isRemote) return true;
        if (node.is("security_manager") && player instanceof FakePlayer) return false;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            RSNode other = RSNode.at(
                node.getWorldObj(),
                node.xCoord + side.offsetX,
                node.yCoord + side.offsetY,
                node.zCoord + side.offsetZ);
            if (other == null || !RSNetworks.connects(node, side, other)) continue;
            if (!allowsPlayerNetwork(other.network, player, Permission.BUILD)) return false;
            if (node.is("security_manager") && !allowsPlayerNetwork(other.network, player, Permission.SECURITY))
                return false;
        }
        return true;
    }

    public static boolean useCard(ItemStack stack, EntityPlayer player) {
        if (!SecurityCards.card(stack)) return false;
        if (player.worldObj.isRemote || player instanceof FakePlayer) return true;
        if (stack != player.getCurrentEquippedItem() || player.openContainer != player.inventoryContainer) return true;
        if (player.isSneaking()) {
            SecurityCards.clear(stack);
            player.inventory.markDirty();
            player.addChatMessage(new ChatComponentTranslation("refinedstorage.security.cleared"));
            return true;
        }
        if (!SecurityCards.fallback(stack) && SecurityCards.player(stack) == null) {
            SecurityCards.bind(stack, player);
            player.inventory.markDirty();
        }
        player.openGui(RefinedStorage.INSTANCE, GUI_CARD, player.worldObj, player.inventory.currentItem, 0, 0);
        return true;
    }

    public static Object openCard(EntityPlayer player, int slot) {
        SecurityCardContainer menu = new SecurityCardContainer(player, slot);
        return menu.canInteractWith(player) ? menu : null;
    }

    @SideOnly(Side.CLIENT)
    public static Object openCardScreen(EntityPlayer player, int slot) {
        return new SecurityCardScreen(new SecurityCardContainer(player, slot));
    }

    @SideOnly(Side.CLIENT)
    public static void tooltip(ItemStack stack, List<String> lines) {
        if (!SecurityCards.card(stack)) return;
        if (SecurityCards.fallback(stack)) {
            lines.add(EnumChatFormatting.GOLD + StatCollector.translateToLocal("refinedstorage.security.fallback"));
        } else if (SecurityCards.player(stack) == null) {
            lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.security.unbound"));
            lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.security.release_hint"));
            return;
        } else {
            lines.add(
                EnumChatFormatting.YELLOW + StatCollector
                    .translateToLocalFormatted("refinedstorage.security.bound", SecurityCards.name(stack)));
        }
        for (Permission permission : Permission.values()) {
            String state = SecurityCards.allowed(stack, permission) ? EnumChatFormatting.GREEN + "+ "
                : EnumChatFormatting.RED + "- ";
            lines.add(
                state + StatCollector.translateToLocal(permission.key)
                    + (SecurityCards.modified(stack, permission) ? " *" : ""));
        }
        lines.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("refinedstorage.security.reset_hint"));
    }

    /** Keep only UUIDs, grants and weak references. A cached policy must not retain an unloaded world. */
    private static final class Snapshot {

        private final ManagerPolicies policies = new ManagerPolicies();
        private final List<Version> versions = new ArrayList<>();
        private final List<SecurityData.Account> detached;

        Snapshot(Collection<RSNode> managers, List<SecurityData.Account> detached) {
            this.detached = detached;
            // A chunk unload must not cause a fallback card to override another manager's explicit player card.
            for (SecurityData.Account account : detached) {
                policies.add(account.owner(), account.cards(), account.fallback());
            }
            for (RSNode manager : managers) {
                versions.add(new Version(new WeakReference<>(manager), manager.revision, manager.owner));
                // A command-placed manager with no owner must never lock a network permanently.
                if (manager.owner == null) continue;
                SecurityData.Account account = SecurityData.Account.read(manager);
                policies.add(account.owner(), account.cards(), account.fallback());
            }
        }

        boolean current(Collection<RSNode> managers, List<SecurityData.Account> detached) {
            if (this.detached != detached || versions.size() != managers.size()) return false;
            int index = 0;
            for (RSNode manager : managers) {
                Version version = versions.get(index++);
                if (version.manager()
                    .get() != manager || version.revision() != manager.revision
                    || !Objects.equals(version.owner(), manager.owner)) return false;
            }
            return true;
        }
    }

    private record Version(WeakReference<RSNode> manager, long revision, UUID owner) {}
}
