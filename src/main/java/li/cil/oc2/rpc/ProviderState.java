/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import li.cil.oc2.Content;
import li.cil.oc2.api.bus.device.Device;
import li.cil.oc2.api.bus.device.ItemDevice;

/**
 * Owned by a single server-side computer. A provider result survives cable changes, VM restarts and
 * alias changes. Its private world data never goes into the portable computer or a network packet.
 */
public final class ProviderState {

    private static final Logger LOG = LogManager.getLogger(ProviderState.class);
    private static final String WORLD_KEY = "OC2ExternalDevices";
    private static final String ITEM_KEY = "oc2:providers";

    private final Map<UUID, Entry> active = new HashMap<>();
    private final Map<UUID, Saved> saved = new HashMap<>();
    private boolean scanning;

    private static final class Entry {

        final RpcDevice base;
        final String provider;
        final String signature;
        final ItemStack stack;
        RpcDevice binding;
        boolean seen;

        Entry(RpcDevice base, String provider, String signature, ItemStack stack) {
            this.base = base;
            this.provider = provider;
            this.signature = signature;
            this.stack = stack;
            binding = base;
        }

        RpcDevice bind(String[] aliases) {
            seen = true;
            RpcDevice next = base;
            for (String alias : aliases) next = next.withAlias(alias);
            if (!binding.aliases()
                .equals(next.aliases())) binding = next;
            return binding;
        }

        void release() {
            base.attachment()
                .release();
        }
    }

    private record Saved(String signature, int slot, ItemStack stack, NBTTagCompound data) {}

    public void begin() {
        scanning = true;
        for (Entry entry : active.values()) entry.seen = false;
    }

    /** A provider reported an invalid energy cost or removed its card while being queried. */
    public void reject(RpcDevice binding) {
        Entry entry = active.get(binding.id());
        if (entry != null && entry.binding == binding) active.remove(binding.id());
        binding.attachment()
            .release();
    }

    /**
     * Call once per distinct physical port and registered provider. A stand-alone query outside a scan
     * gets a short-lived binding, released when the caller's buses close.
     */
    public RpcDevice acquire(UUID id, String provider, String signature, int slot, ItemStack stack,
        BooleanSupplier present, BooleanSupplier access, Supplier<? extends Optional<? extends Device>> factory,
        String... aliases) {
        Entry previous = active.get(id);
        if (previous != null && previous.stack == stack
            && previous.signature.equals(signature)
            && previous.base.isPresent()) return previous.bind(aliases);

        Device device = factory.get()
            .orElse(null);
        if (device == null) return null;
        boolean accepted = false;
        try {
            if (!present.getAsBoolean()) return null;
            if (stack != null && stack.hasTagCompound()) {
                NBTTagCompound data = stack.getTagCompound()
                    .getCompoundTag(ITEM_KEY);
                if (data.hasKey(provider, 10)) {
                    ((ItemDevice) device).importFromItemStack(
                        (NBTTagCompound) data.getCompoundTag(provider)
                            .copy());
                }
            }
            Saved old = saved.get(id);
            if (previous == null && old != null
                && old.stack == stack
                && old.slot == slot
                && old.signature.equals(signature)) {
                device.deserializeNBT((NBTTagCompound) old.data.copy());
            }
            RpcDevice base = RpcDevice
                .external(id, device, slot, present, access, RpcDevice.itemAliases(stack, Item.itemRegistry));
            Entry entry = new Entry(base, provider, signature, stack);
            RpcDevice result = entry.bind(aliases);
            if (!present.getAsBoolean()) return null;
            if (scanning) {
                base.attachment()
                    .retain();
                active.put(id, entry);
                if (previous != null) previous.release();
            }
            accepted = true;
            return result;
        } finally {
            if (!accepted) {
                try {
                    device.dispose();
                } catch (RuntimeException | LinkageError error) {
                    LOG.warn("Failed to release rejected OC2 device " + provider, error);
                }
            }
        }
    }

    /** Only finish a complete physical scan. A missing chunk must not evict pending private data. */
    public void finish() {
        scanning = false;
        saved.clear();
        active.values()
            .removeIf(entry -> {
                if (entry.seen) return false;
                entry.release();
                return true;
            });
    }

    /** Called with the VM paused and before a slot is changed, a case is broken, or a robot is packed. */
    public void exportCards() {
        for (Entry entry : active.values()) {
            if (entry.stack == null) continue;
            try {
                if (!entry.base.isPresent()) continue;
                NBTTagCompound data = new NBTTagCompound();
                ((ItemDevice) entry.base.externalDevice()).exportToItemStack(data);
                if (!entry.base.isPresent()) continue;
                ItemStack stack = entry.stack;
                NBTTagCompound old = stack.hasTagCompound() ? stack.getTagCompound()
                    .getCompoundTag(ITEM_KEY) : new NBTTagCompound();
                if (data.hasNoTags() ? !old.hasKey(entry.provider) : data.equals(old.getTag(entry.provider))) continue;
                ItemStack copy = stack.copy();
                NBTTagCompound root = copy.hasTagCompound() ? copy.getTagCompound() : new NBTTagCompound();
                NBTTagCompound providers = root.getCompoundTag(ITEM_KEY);
                if (data.hasNoTags()) providers.removeTag(entry.provider);
                else providers.setTag(entry.provider, data.copy());
                if (providers.hasNoTags()) root.removeTag(ITEM_KEY);
                else root.setTag(ITEM_KEY, providers);
                copy.setTagCompound(root.hasNoTags() ? null : root);
                if (Content.fitsPacket(copy)) stack.setTagCompound(copy.getTagCompound());
                else LOG.warn("OC2 portable state exceeds the Forge packet limit for " + entry.provider);
            } catch (RuntimeException | LinkageError error) {
                LOG.warn("Failed to export OC2 card " + entry.provider, error);
            }
        }
    }

    private void snapshot() {
        active.forEach((id, entry) -> {
            try {
                // A block's chunk may already have unloaded before the owner can save it.
                if (entry.stack != null && !entry.base.isPresent()) {
                    saved.remove(id);
                    return;
                }
                NBTTagCompound data = entry.base.externalDevice()
                    .serializeNBT();
                if (data == null || data.hasNoTags()) saved.remove(id);
                else saved.put(
                    id,
                    new Saved(entry.signature, entry.base.externalSlot(), entry.stack, (NBTTagCompound) data.copy()));
            } catch (RuntimeException | LinkageError error) {
                LOG.warn("Failed to save OC2 device " + entry.provider, error);
            }
        });
    }

    public void write(NBTTagCompound tag, IInventory inventory) {
        snapshot();
        NBTTagList list = new NBTTagList();
        saved.forEach((id, value) -> {
            if (value.stack != null && inventory.getStackInSlot(value.slot) != value.stack) return;
            NBTTagCompound entry = new NBTTagCompound();
            entry.setLong("Most", id.getMostSignificantBits());
            entry.setLong("Least", id.getLeastSignificantBits());
            entry.setString("Signature", value.signature);
            entry.setInteger("Slot", value.slot);
            entry.setTag("State", value.data.copy());
            list.appendTag(entry);
        });
        if (list.tagCount() > 0) tag.setTag(WORLD_KEY, list);
        else tag.removeTag(WORLD_KEY);
    }

    public void read(NBTTagCompound tag, IInventory inventory) {
        clear();
        NBTTagList list = tag.getTagList(WORLD_KEY, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getInteger("Slot");
            if (slot < -1 || slot >= inventory.getSizeInventory()) continue;
            ItemStack stack = slot < 0 ? null : inventory.getStackInSlot(slot);
            if (slot >= 0 && stack == null) continue;
            UUID id = new UUID(entry.getLong("Most"), entry.getLong("Least"));
            saved.put(
                id,
                new Saved(
                    entry.getString("Signature"),
                    slot,
                    stack,
                    (NBTTagCompound) entry.getCompoundTag("State")
                        .copy()));
        }
    }

    /** Forge can reactivate an unloaded chunk instance without readFromNBT. Keep an unmounted snapshot. */
    public void unload() {
        exportCards();
        snapshot();
        release();
    }

    public void clear() {
        saved.clear();
        release();
    }

    private void release() {
        scanning = false;
        active.values()
            .forEach(Entry::release);
        active.clear();
    }
}
