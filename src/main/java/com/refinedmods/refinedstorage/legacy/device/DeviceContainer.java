package com.refinedmods.refinedstorage.legacy.device;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.fluids.FluidStack;

import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.automation.RSInterfaceNode;
import com.refinedmods.refinedstorage.legacy.automation.RSRegulator;
import com.refinedmods.refinedstorage.legacy.craft.RSCrafting;
import com.refinedmods.refinedstorage.legacy.craft.RSPattern;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;
import com.refinedmods.refinedstorage.legacy.menu.RSContext;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.security.RSAccess.Permission;
import com.refinedmods.refinedstorage.legacy.storage.RSStorage;

/**
 * Legacy counterpart of the device container menus. Real inventory slots use vanilla synchronization.
 * Filters are resource identities, never inventory slots, and a client can only edit a specific exposed field.
 */
public final class DeviceContainer extends RSContainer {

    private static final int MAX_FILTER_BYTES = 16 * 1024;
    final DeviceLayout layout;
    final List<DeviceOption> options;
    final RSNode node;
    final RSKey[] tanks = new RSKey[18];
    final int[] levels = new int[18];
    private final DeviceStatus status = new DeviceStatus();
    private NBTTagCompound lastConfiguration;
    private long revision = Long.MIN_VALUE;
    int settingsVersion;
    private int ticks;
    NBTTagCompound details = new NBTTagCompound();
    boolean editable;

    public DeviceContainer(RSContext context) {
        super(context);
        node = context.node;
        layout = DeviceLayout.of(node);
        options = DeviceOption.forNode(node);
        for (int i = 0; i < node.slots(); i++) {
            addSlotToContainer(new DeviceSlot(i, layout.slotX(i), layout.slotY(i)));
        }
        for (int i = 0; i < node.upgradeSlots(); i++) {
            addSlotToContainer(new DeviceSlot(node.slots() + i, DeviceLayout.LEFT + 187, 6 + 18 * i));
        }
        addPlayerSlots(DeviceLayout.LEFT + 8, layout.inventoryY());
    }

    private boolean mayEdit() {
        if (context.player.worldObj.isRemote) return editable;
        if (node.is("security_manager")) return context.allows(Permission.SECURITY);
        return context.allows(Permission.CONFIGURE) && (!node.is("relay")
            || (context.allows(Permission.SECURITY) && RSAccess.canConnect(node, context.player)));
    }

    private NBTTagCompound settings(boolean canEdit) {
        NBTTagCompound config = new NBTTagCompound();
        node.writeConfig(config);
        config.setBoolean("editable", canEdit);
        config.setInteger("version", settingsVersion);
        return config;
    }

    /** A configuration edit may race another viewer. Inventory-only changes must not invalidate an open editor. */
    private boolean currentSettings(NBTTagCompound payload) {
        if (lastConfiguration == null || !payload.hasKey("version", NBT.TAG_INT)
            || payload.getInteger("version") != settingsVersion) return false;
        return revision == node.revision || settings(true).equals(lastConfiguration);
    }

    private final class DeviceSlot extends Slot {

        private final boolean storesResources;

        DeviceSlot(int index, int x, int y) {
            super(node, index, x, y);
            storesResources = index < node.slots() && (node.is("disk_drive") || node.is("disk_interface")
                || node.is("interface")
                || node.is("autocrafter"));
        }

        @Override
        public int getSlotStackLimit() {
            return node.slotLimit(getSlotIndex());
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            if (!mayEdit() || (storesResources && !context.allows(Permission.INSERT))) return false;
            if (node.is("interface") && getSlotIndex() < tanks.length && tanks[getSlotIndex()] != null) return false;
            return node.isItemValidForSlot(getSlotIndex(), stack);
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            return mayEdit() && (!storesResources || context.allows(Permission.EXTRACT));
        }
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (context.player.worldObj.isRemote || context.player.openContainer != this
            || !context.valid()
            || windowId <= 0) return;
        boolean canEdit = mayEdit();
        boolean changed = revision != node.revision || editable != canEdit || lastConfiguration == null;
        if (changed) {
            NBTTagCompound config = settings(canEdit);
            if (!config.equals(lastConfiguration)) {
                config.setInteger("version", ++settingsVersion);
                send("settings", config);
                lastConfiguration = config;
            }
            revision = node.revision;
            editable = canEdit;
        }
        // Per-device progress is independent of the config revision. Only send actual changes.
        if (changed || ticks % 5 == 0) {
            NBTTagCompound next = status.snapshot(node, ticks);
            if (!details.equals(next)) {
                send("status", next);
                details = next;
            }
        }
        ticks++;
    }

    @Override
    public void receive(String action, NBTTagCompound payload) {
        if ("settings".equals(action)) {
            editable = payload.getBoolean("editable");
            settingsVersion = payload.getInteger("version");
            node.readConfig(payload);
        } else if ("status".equals(action)) {
            details = payload;
            if (!node.is("interface")) return;
            for (int i = 0; i < tanks.length; i++) {
                NBTTagCompound tank = payload.getCompoundTag("tank" + i);
                tanks[i] = RSKey.read(tank);
                levels[i] = tank.getInteger("amount");
            }
        }
    }

    @Override
    public void action(EntityPlayer player, String action, NBTTagCompound payload) {
        if (player != context.player || player.worldObj.isRemote || !context.valid() || !mayEdit()) return;
        switch (action) {
            case "option" -> editOption(payload);
            case "filter", "drag", "clear", "amount", "adjust", "quick" -> editFilter(action, payload);
            case "tank" -> interactTank(player, payload);
            case "unlock" -> {
                int lock = node.config.getInteger("lock");
                if (node.is("autocrafter") && node.online()
                    && RSCrafting.head(node) == node
                    && (lock == 1 || lock == 3)
                    && RSCrafting.locked(node)) {
                    RSCrafting.unlock(node);
                }
            }
            default -> {}
        }
    }

    private void interactTank(EntityPlayer player, NBTTagCompound payload) {
        if (!(node instanceof RSInterfaceNode iface) || !payload.hasKey("slot", NBT.TAG_INT)) return;
        int slot = payload.getInteger("slot");
        if (slot < 0 || slot >= tanks.length) return;
        FluidStack fluid = RSFluids.contained(player.inventory.getItemStack());
        if (!context.allows(fluid == null ? Permission.EXTRACT : Permission.INSERT)) return;
        if (iface.interact(slot, player)) ticks = 0;
    }

    private void editOption(NBTTagCompound payload) {
        if (!payload.hasKey("index", NBT.TAG_INT)) return;
        int index = payload.getInteger("index");
        if (index < 0 || index >= options.size()) return;
        DeviceOption option = options.get(index);
        if (!enabled(option)) return;
        if ((option.choices == 0 || option == DeviceOption.VOID && payload.getBoolean("confirm"))
            && !currentSettings(payload)) return;
        if (option == DeviceOption.NAME) {
            if (!payload.hasKey("name", NBT.TAG_STRING)) return;
            String name = payload.getString("name")
                .trim();
            if (name.length() > 32 || !name.equals(ChatAllowedCharacters.filerAllowedCharacters(name))
                || name.chars()
                    .anyMatch(Character::isISOControl))
                return;
            node.config.setString("name", name);
        } else if (option.choices == 0) {
            if (!payload.hasKey("priority", NBT.TAG_INT)) return;
            int mode = payload.getInteger("direction");
            if (mode < 0 || mode > 2 || mode != 0 && option != DeviceOption.PRIORITIES) return;
            option.priorityMode(mode)
                .set(node, payload.getInteger("priority"));
        } else {
            int now = option.value(node);
            int next = Math.floorMod(now + (payload.getBoolean("reverse") ? -1 : 1), option.choices);
            // A stale click to disable voiding must never arm it again after another person has turned it off.
            if (option == DeviceOption.VOID && (next != 0) != payload.getBoolean("confirm")) return;
            option.set(node, next);
        }
        node.changed();
    }

    boolean enabled(DeviceOption option) {
        boolean client = context.player.worldObj.isRemote;
        if (option == DeviceOption.LOCK) return client ? details.getBoolean("head") : RSCrafting.head(node) == node;
        if (option == DeviceOption.ENERGY && !(client ? details.getBoolean("energyRequired") : RSEnergy.required()))
            return false;
        return option.enabled(node);
    }

    boolean numbered() {
        if (node.is("detector") || node.is("interface")) return true;
        if (!node.is("importer") && !node.is("exporter")) return false;
        for (int i = 0; i < node.upgradeSlots(); i++) {
            if (RSRegulator.blank(node.getStackInSlot(node.slots() + i))) return true;
        }
        return false;
    }

    long minAmount() {
        return node.is("detector") ? 0 : 1;
    }

    long maxAmount(RSKey key) {
        if (!node.is("interface")) return Long.MAX_VALUE;
        return key.isFluid() ? RSInterfaceNode.CAPACITY : Math.min(64, key.limit());
    }

    boolean fluidFilter(boolean requested) {
        return RSContent.isStorageBlock(node.id) ? RSStorage.isFluid(node.id) : requested;
    }

    private boolean knownTag(RSKey key) {
        if (context.storage() != null && context.storage()
            .contains(key)) return true;
        if (heldKey(key, context.player.inventory.getItemStack())) return true;
        for (ItemStack stack : context.player.inventory.mainInventory) {
            if (heldKey(key, stack)) return true;
        }
        return false;
    }

    private static boolean heldKey(RSKey key, ItemStack stack) {
        return stack != null && key.equals(key.isFluid() ? RSKey.of(RSFluids.contained(stack)) : RSKey.of(stack));
    }

    private void editFilter(String action, NBTTagCompound payload) {
        if (!DeviceOption.canFilter(node) || !payload.hasKey("slot", NBT.TAG_INT)) return;
        int slot = payload.getInteger("slot");
        if (slot < 0 || slot >= node.filterSlots()) return;
        RSKey key = node.filters[slot];
        // Check just the target slot so two quick edits to different slots can both succeed before resync.
        if ("clear".equals(action) || "filter".equals(action) || "drag".equals(action)) {
            if (key == null ? payload.hasKey("previous")
                : !key.write()
                    .equals(payload.getCompoundTag("previous")))
                return;
        }
        long amount = 1;
        switch (action) {
            case "clear" -> key = null;
            case "amount" -> {
                if (!numbered() || key == null || !payload.hasKey("amount", NBT.TAG_LONG) || !currentSettings(payload))
                    return;
                amount = payload.getLong("amount");
            }
            case "adjust" -> {
                if (!numbered() || key == null
                    || !payload.getCompoundTag("key")
                        .equals(key.write()))
                    return;
                int step = payload.getInteger("step");
                if (Math.abs(step) != 1 && Math.abs(step) != 10 && Math.abs(step) != 100) return;
                amount = DeviceOption.adjust(node.amounts[slot], step, minAmount(), maxAmount(key));
            }
            case "drag" -> {
                // NEI provides a ghost ingredient. Decode only a known item/fluid with a bounded tag, then
                // store the canonical key. No stack from this packet is inserted into a real inventory.
                NBTTagCompound ghost = payload.getCompoundTag("key");
                if (encodedSize(ghost) > MAX_FILTER_BYTES || ghost.getInteger("meta") >= Short.MAX_VALUE) return;
                key = RSKey.read(ghost);
                if (key == null || ghost.hasKey("tag") && !knownTag(key) || !RSPattern.safe(key)) return;
                amount = payload.getLong("amount");
            }
            case "filter", "quick" -> {
                ItemStack held;
                if ("quick".equals(action)) {
                    if (key != null || !payload.hasKey("playerSlot", NBT.TAG_INT)) return;
                    int from = payload.getInteger("playerSlot");
                    if (from < 0 || from >= context.player.inventory.mainInventory.length) return;
                    held = context.player.inventory.getStackInSlot(from);
                } else {
                    held = context.player.inventory.getItemStack();
                }
                if (held == null || held.stackSize < 1) return;
                boolean fluid = fluidFilter(payload.getBoolean("fluid"));
                FluidStack contained = fluid ? RSFluids.contained(held) : null;
                if (fluid && contained == null) return;
                key = fluid ? RSKey.of(contained) : RSKey.of(held);
                if (key == null || encodedSize(key.write()) > MAX_FILTER_BYTES) return;
                amount = fluid ? contained.amount : held.stackSize;
            }
            default -> {
                return;
            }
        }
        if (key != null && RSContent.isStorageBlock(node.id) && key.isFluid() != RSStorage.isFluid(node.id)) return;
        long bounded = key == null ? 1 : Math.max(minAmount(), Math.min(maxAmount(key), amount));
        if (java.util.Objects.equals(key, node.filters[slot]) && bounded == node.amounts[slot]) return;
        if (key != null && !key.equals(node.filters[slot])) node.config.removeTag("void");
        node.filters[slot] = key;
        node.amounts[slot] = bounded;
        if (!DeviceOption.hasAllowList(node)) node.config.removeTag("void");
        node.changed();
    }
}
