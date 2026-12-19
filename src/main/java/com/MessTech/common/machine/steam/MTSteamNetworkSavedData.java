package com.MessTech.common.machine.steam;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.Constants;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.relauncher.Side;

/** One ordinary-steam ledger per save. Balances belong to network owners, including while they are away. */
public final class MTSteamNetworkSavedData extends WorldSavedData {

    private static final String NAME = "messtech_wireless_steam";

    private final Map<UUID, BigInteger> balances = new HashMap<>();
    /** Only guests have an entry. Every value is a network owner who is not a guest in another network. */
    private final Map<UUID, UUID> memberships = new HashMap<>();

    /** Public constructor required by MapStorage. */
    public MTSteamNetworkSavedData(String name) {
        super(name);
    }

    static synchronized MTSteamNetworkSavedData get() {
        if (FMLCommonHandler.instance()
            .getEffectiveSide() != Side.SERVER) return null;
        // Avoid worldServerForDimension(0), which attempts to hotload the overworld during shutdown.
        World world = DimensionManager.getWorld(0);
        if (world == null || world.mapStorage == null) return null;
        MapStorage storage = world.mapStorage;
        WorldSavedData saved = storage.loadData(MTSteamNetworkSavedData.class, NAME);
        if (saved instanceof MTSteamNetworkSavedData data) return data;
        MTSteamNetworkSavedData created = new MTSteamNetworkSavedData(NAME);
        storage.setData(NAME, created);
        return created;
    }

    synchronized UUID networkOf(UUID player) {
        return memberships.getOrDefault(player, player);
    }

    synchronized BigInteger balance(UUID player) {
        return balances.getOrDefault(networkOf(player), BigInteger.ZERO);
    }

    /** Signed admin adjustment or device upload. Failed withdrawals leave the balance untouched. */
    synchronized boolean adjust(UUID player, BigInteger delta) {
        return setBalance(player, balance(player).add(delta));
    }

    synchronized boolean setBalance(UUID player, BigInteger litres) {
        if (litres.signum() < 0) return false;
        UUID network = networkOf(player);
        if (litres.signum() == 0) {
            if (balances.remove(network) != null) markDirty();
        } else if (!litres.equals(balances.put(network, litres))) {
            markDirty();
        }
        return true;
    }

    synchronized long draw(UUID player, long requested) {
        if (requested <= 0) return 0L;
        BigInteger balance = balance(player);
        if (balance.signum() == 0) return 0L;
        BigInteger drawn = balance.min(BigInteger.valueOf(requested));
        setBalance(player, balance.subtract(drawn));
        return drawn.longValueExact();
    }

    /**
     * Resolve the target once and change only this player's routing. The old balance remains in the old network.
     * Targeting oneself exits a shared network. An owner with guests cannot redirect those guests' devices by
     * changing teams, so those memberships must first be reassigned or removed.
     */
    synchronized boolean join(UUID player, UUID target) {
        UUID network = player.equals(target) ? player : networkOf(target);
        if (network.equals(networkOf(player))) return true;
        if (memberships.containsValue(player)) return false;
        if (player.equals(network)) {
            memberships.remove(player);
        } else {
            memberships.put(player, network);
        }
        markDirty();
        return true;
    }

    @Override
    public synchronized void writeToNBT(NBTTagCompound tag) {
        NBTTagList accounts = new NBTTagList();
        balances.forEach((owner, litres) -> {
            NBTTagCompound account = new NBTTagCompound();
            account.setString("owner", owner.toString());
            account.setByteArray("litres", litres.toByteArray());
            accounts.appendTag(account);
        });
        tag.setTag("accounts", accounts);

        NBTTagList members = new NBTTagList();
        memberships.forEach((player, owner) -> {
            NBTTagCompound member = new NBTTagCompound();
            member.setString("player", player.toString());
            member.setString("owner", owner.toString());
            members.appendTag(member);
        });
        tag.setTag("members", members);
    }

    @Override
    public synchronized void readFromNBT(NBTTagCompound tag) {
        balances.clear();
        memberships.clear();
        NBTTagList accounts = tag.getTagList("accounts", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < accounts.tagCount(); ++i) {
            NBTTagCompound account = accounts.getCompoundTagAt(i);
            UUID owner = readId(account, "owner");
            byte[] bytes = account.getByteArray("litres");
            if (owner == null || bytes.length == 0) continue;
            BigInteger litres = new BigInteger(bytes);
            if (litres.signum() > 0) balances.put(owner, litres);
        }

        NBTTagList members = tag.getTagList("members", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < members.tagCount(); ++i) {
            NBTTagCompound member = members.getCompoundTagAt(i);
            UUID player = readId(member, "player");
            UUID owner = readId(member, "owner");
            if (player != null && owner != null && !player.equals(owner)) memberships.put(player, owner);
        }
        // A corrupt chain or cycle cannot grant access to another network via a guest.
        memberships.values()
            .removeIf(new HashSet<>(memberships.keySet())::contains);
    }

    private static UUID readId(NBTTagCompound tag, String key) {
        try {
            String text = tag.getString(key);
            UUID id = UUID.fromString(text);
            return id.toString()
                .equalsIgnoreCase(text) ? id : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
