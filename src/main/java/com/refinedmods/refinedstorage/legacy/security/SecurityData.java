package com.refinedmods.refinedstorage.legacy.security;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.util.Constants.NBT;

import com.refinedmods.refinedstorage.api.network.security.SecurityPolicy;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;

/**
 * Last committed card policies by physical manager, shared between dimensions. No block or chunk lookup is needed
 * when part of an RS network unloads. A replacement manager at the same coordinates gets a new identity.
 */
public final class SecurityData extends WorldSavedData {

    private static final String NAME = "refinedstorage_security";
    private static final String MANAGER_ID = "SecurityManagerId";
    private static final int FALLBACK = 18;
    private static final int VERSION = 1;
    private final Map<String, Account> managers = new HashMap<>();
    private String saveId;
    private long revision;

    public SecurityData(String name) {
        super(name);
    }

    static SecurityData get(World world) {
        if (world == null || world.isRemote || world.mapStorage == null) return null;
        SecurityData data = (SecurityData) world.mapStorage.loadData(SecurityData.class, NAME);
        if (data == null) {
            data = new SecurityData(NAME);
            data.saveId = UUID.randomUUID()
                .toString();
            world.mapStorage.setData(NAME, data);
        }
        // MapStorage may cache an uninitialized WorldSavedData after a read failure. Never overwrite it.
        return data.saveId == null ? null : data;
    }

    long revision() {
        return revision;
    }

    Reference update(RSNode manager) {
        String id = manager.data.getString(MANAGER_ID);
        Account previous = managers.get(id);
        if (id.isEmpty() || (previous != null && !previous.here(manager))) {
            id = UUID.randomUUID()
                .toString();
            manager.data.setString(MANAGER_ID, id);
            manager.markDirty();
        }
        Account next = Account.read(manager);
        if (!next.equals(previous)) {
            managers.put(id, next);
            changed();
        }
        return new Reference(id, saveId, next.owner());
    }

    void remove(RSNode manager) {
        String id = manager.data.getString(MANAGER_ID);
        Account previous = managers.get(id);
        if (previous != null && previous.here(manager)) {
            managers.remove(id);
            changed();
        }
    }

    private void changed() {
        revision++;
        markDirty();
    }

    /** A missing registry after a damaged save is different from a known manager having been dismantled. */
    boolean retired(Reference ref) {
        return saveId != null && saveId.equals(ref.save())
            && !ref.id()
                .isEmpty()
            && !managers.containsKey(ref.id());
    }

    Account resolve(Reference ref) {
        if (saveId == null || !saveId.equals(ref.save())) return null;
        Account account = managers.get(ref.id());
        return account != null && account.owner()
            .equals(ref.owner()) ? account : null;
    }

    // getTagList silently substitutes an empty list for the wrong element type. A damaged list must not
    // be interpreted as "all managers retired" or "no matching player, use the fallback".
    private static NBTTagList compounds(NBTTagCompound tag, String key) {
        if (!(tag.getTag(key) instanceof NBTTagList list)) return null;
        return list.tagCount() == 0 || list.func_150303_d() == NBT.TAG_COMPOUND ? list : null;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        saveId = null;
        managers.clear();
        revision++;
        if (tag.getInteger("Version") != VERSION || tag.getString("Save")
            .isEmpty()) return;
        NBTTagList list = compounds(tag, "Managers");
        if (list == null) return;
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            String id = entry.getString("Id");
            if (id.isEmpty() || managers.containsKey(id)) return;
            Account account = Account.read(entry);
            if (account == null) return;
            managers.put(id, account);
        }
        saveId = tag.getString("Save");
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        if (saveId == null) throw new IllegalStateException("Cannot overwrite unread Refined Storage security data");
        tag.setInteger("Version", VERSION);
        tag.setString("Save", saveId);
        NBTTagList list = new NBTTagList();
        managers.forEach((id, account) -> {
            NBTTagCompound entry = account.write();
            entry.setString("Id", id);
            list.appendTag(entry);
        });
        tag.setTag("Managers", list);
    }

    record Reference(String id, String save, UUID owner) {

        NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("Id", id);
            tag.setString("Save", save);
            putUUID(tag, owner);
            return tag;
        }

        static Reference read(NBTTagCompound tag) {
            return new Reference(tag.getString("Id"), tag.getString("Save"), getUUID(tag));
        }
    }

    record Account(int dimension, int x, int y, int z, UUID owner, Map<UUID, SecurityPolicy> cards,
        SecurityPolicy fallback) {

        boolean here(RSNode node) {
            return dimension == node.getWorldObj().provider.dimensionId && x == node.xCoord
                && y == node.yCoord
                && z == node.zCoord;
        }

        static Account read(RSNode manager) {
            Map<UUID, SecurityPolicy> cards = new HashMap<>();
            for (int i = 0; i < FALLBACK; i++) {
                ItemStack stack = manager.getStackInSlot(i);
                if (RSAccess.validCard(stack, false))
                    cards.put(SecurityCards.player(stack), SecurityCards.policy(stack));
            }
            ItemStack fallback = manager.getStackInSlot(FALLBACK);
            return new Account(
                manager.getWorldObj() == null ? 0 : manager.getWorldObj().provider.dimensionId,
                manager.xCoord,
                manager.yCoord,
                manager.zCoord,
                manager.owner,
                cards,
                RSAccess.validCard(fallback, true) ? SecurityCards.policy(fallback) : null);
        }

        NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("Dimension", dimension);
            tag.setInteger("X", x);
            tag.setInteger("Y", y);
            tag.setInteger("Z", z);
            putUUID(tag, owner);
            if (fallback != null) tag.setInteger("Fallback", mask(fallback));
            NBTTagList entries = new NBTTagList();
            cards.forEach((player, policy) -> {
                NBTTagCompound entry = new NBTTagCompound();
                putUUID(entry, player);
                entry.setInteger("Grants", mask(policy));
                entries.appendTag(entry);
            });
            tag.setTag("Cards", entries);
            return tag;
        }

        static Account read(NBTTagCompound tag) {
            Map<UUID, SecurityPolicy> cards = new HashMap<>();
            NBTTagList entries = compounds(tag, "Cards");
            UUID owner = getUUID(tag);
            if (entries == null || entries.tagCount() > FALLBACK || owner == null) return null;
            for (int i = 0; i < entries.tagCount(); ++i) {
                NBTTagCompound entry = entries.getCompoundTagAt(i);
                UUID player = getUUID(entry);
                if (player == null || cards.containsKey(player) || !entry.hasKey("Grants", NBT.TAG_INT)) return null;
                cards.put(player, unmask(entry.getInteger("Grants")));
            }
            return new Account(
                tag.getInteger("Dimension"),
                tag.getInteger("X"),
                tag.getInteger("Y"),
                tag.getInteger("Z"),
                owner,
                cards,
                tag.hasKey("Fallback", NBT.TAG_INT) ? unmask(tag.getInteger("Fallback")) : null);
        }

        private static int mask(SecurityPolicy policy) {
            int mask = 0;
            for (Permission permission : Permission.values()) {
                if (policy.isAllowed(permission)) mask |= permission.bit;
            }
            return mask;
        }

        private static SecurityPolicy unmask(int mask) {
            Set<com.refinedmods.refinedstorage.api.network.security.Permission> allowed = new HashSet<>();
            for (Permission permission : Permission.values()) {
                if ((mask & permission.bit) != 0) allowed.add(permission);
            }
            return new SecurityPolicy(allowed);
        }
    }

    private static void putUUID(NBTTagCompound tag, UUID id) {
        if (id == null) return;
        tag.setLong("Most", id.getMostSignificantBits());
        tag.setLong("Least", id.getLeastSignificantBits());
    }

    private static UUID getUUID(NBTTagCompound tag) {
        if (!tag.hasKey("Most", NBT.TAG_LONG) || !tag.hasKey("Least", NBT.TAG_LONG)) return null;
        return new UUID(tag.getLong("Most"), tag.getLong("Least"));
    }
}
