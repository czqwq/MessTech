/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.oc;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import li.cil.oc.api.Driver;
import li.cil.oc.api.driver.Item;
import li.cil.oc.api.driver.item.Slot;
import li.cil.oc.api.network.Component;
import li.cil.oc.api.network.EnvironmentHost;
import li.cil.oc.api.network.Node;
import li.cil.oc.server.component.UpgradeDatabase;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;

/**
 * OC's DatabaseAccess helper checks for UpgradeDatabase, not just the public Database interface. Keep the
 * original component and OC inventory format, including its zero-count ghost stacks and tier-specific limits.
 */
final class NativeDatabases implements EnvironmentHost {

    private final MachineHost host;
    private final Node computer;
    private final int firstSlot;
    private final ItemStack[] seen = new ItemStack[4];
    private final Mounted[] mounted = new Mounted[4];

    NativeDatabases(MachineHost host, Node computer) {
        this.host = host;
        this.computer = computer;
        firstSlot = host.robot() ? 8 : 10;
    }

    void sync() {
        if (!Config.allowOCComponents || computer.network() == null) {
            remove();
            return;
        }
        // A single click can move the same stack from a higher slot to a lower one. Release all old node
        // addresses before mounting the first new stack, or OC will see two live databases with the same id.
        for (int i = 0; i < mounted.length; i++) {
            if (seen[i] == null) continue;
            ItemStack stack = host.hardware()
                .getStackInSlot(firstSlot + i);
            if (seen[i] != stack || mounted[i] != null && (stack.stackSize <= 0 || !mounted[i].connected(computer))) {
                detach(i);
            }
        }
        for (int i = 0; i < mounted.length; i++) {
            ItemStack stack = host.hardware()
                .getStackInSlot(firstSlot + i);
            if (seen[i] == stack) continue;
            seen[i] = stack;
            try {
                if (NativeUpgrades.accepts(stack)) mounted[i] = mount(stack);
            } catch (RuntimeException | LinkageError error) {
                // Retry a failed upgrade only after the actual item changes.
                OC2.LOG.warn("Could not mount OC database in slot {}", firstSlot + i + 1, error);
            }
        }
    }

    private Mounted mount(ItemStack stack) {
        Item driver = Driver.driverFor(stack, getClass());
        if (driver == null || !Slot.Upgrade.equals(driver.slot(stack))) return null;
        // Both the OC inventory constructor and dataTag may add tags. A failed mount must leave the item untouched.
        NBTTagCompound original = stack.hasTagCompound() ? (NBTTagCompound) stack.getTagCompound()
            .copy() : null;
        Mounted card = null;
        try {
            card = connect(stack, driver);
            return card;
        } finally {
            if (card == null) stack.setTagCompound(original);
        }
    }

    private Mounted connect(ItemStack stack, Item driver) {
        if (!(driver.createEnvironment(stack, this) instanceof UpgradeDatabase original)) return null;
        // The native driver supplies OC's DatabaseInventory backed by the actual ItemStack.
        // Its component has not yet joined a network. Bind the callbacks to a guarded view of that inventory.
        UpgradeDatabase environment = new UpgradeDatabase(new GuardedData(host, stack, original.data()));
        if (!(environment.node() instanceof Component component) || !"database".equals(component.name())) return null;
        Mounted card = new Mounted(stack, driver, environment, component);
        NBTTagCompound data = driver.dataTag(stack);
        if (data == null) return null;
        if (data.hasKey("node", 10)) {
            String saved = data.getCompoundTag("node")
                .getString("address");
            if (!saved.isEmpty() && saved.length() <= 128) {
                NBTTagCompound address = new NBTTagCompound();
                address.setString("address", saved);
                component.load(address);
            }
        }
        try {
            computer.connect(component);
            if (!card.connected(computer)) throw new IllegalStateException("OC database disconnected");
            if (!card.save()) throw new IllegalArgumentException("OC database item too large");
            markChanged();
            return card;
        } catch (RuntimeException | LinkageError error) {
            component.remove();
            throw error;
        }
    }

    void save() {
        for (Mounted card : mounted) {
            if (card != null) card.save();
        }
    }

    void remove() {
        for (int i = 0; i < mounted.length; i++) detach(i);
    }

    private void detach(int index) {
        Mounted card = mounted[index];
        mounted[index] = null;
        seen[index] = null;
        if (card != null) {
            try {
                card.save();
            } finally {
                card.component.remove();
            }
        }
    }

    int slot(String address) {
        for (int i = 0; i < mounted.length; i++) {
            Mounted card = mounted[i];
            if (card != null && address.equals(card.component.address()) && card.connected(computer)) {
                return firstSlot + i + 1;
            }
        }
        return -1;
    }

    @Override
    public World world() {
        return host.world();
    }

    @Override
    public double xPosition() {
        return host.x() + 0.5;
    }

    @Override
    public double yPosition() {
        return host.y() + 0.5;
    }

    @Override
    public double zPosition() {
        return host.z() + 0.5;
    }

    @Override
    public void markChanged() {
        host.changed();
    }

    private record Mounted(ItemStack stack, Item driver, UpgradeDatabase database, Component component) {

        boolean connected(Node computer) {
            return component.network() != null && component.network() == computer.network()
                && component.isNeighborOf(computer);
        }

        boolean save() {
            NBTTagCompound data = driver.dataTag(stack);
            String address = component.address();
            if (data == null || address == null) return false;
            NBTTagCompound previous = data.hasKey("node", 10) ? data.getCompoundTag("node") : null;
            if (previous != null && address.equals(previous.getString("address"))) return true;
            database.save(data);
            if (!Content.fitsPacket(stack)) {
                if (previous == null) data.removeTag("node");
                else data.setTag("node", previous);
                return false;
            }
            return true;
        }
    }

    /** A native store operation may originate in a different OC machine. Check the stack at the inventory boundary. */
    private record GuardedData(MachineHost host, ItemStack stack, IInventory data) implements IInventory {

        @Override
        public int getSizeInventory() {
            return data.getSizeInventory();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return data.getStackInSlot(slot);
        }

        @Override
        public void setInventorySlotContents(int slot, ItemStack value) {
            if (slot < 0 || slot >= data.getSizeInventory()) throw new IllegalArgumentException("Invalid OC slot");
            ItemStack previous = data.getStackInSlot(slot);
            if (previous == null && value == null) return;
            // OC sets the count of its input stack to zero. Keep the physical source intact, and restore the
            // original NBT (including missing tags) if a new sample cannot travel in a 1.7.10 inventory packet.
            NBTTagCompound before = (NBTTagCompound) stack.getTagCompound()
                .copy();
            boolean accepted = false;
            try {
                data.setInventorySlotContents(slot, value == null ? null : value.copy());
                if (!Content.fitsPacket(stack)) throw new IllegalArgumentException("OC database contents too large");
                accepted = true;
            } finally {
                if (!accepted) {
                    try {
                        data.setInventorySlotContents(slot, previous);
                    } finally {
                        stack.setTagCompound(before);
                    }
                }
            }
            host.changed();
        }

        @Override
        public ItemStack decrStackSize(int slot, int count) {
            return null;
        }

        @Override
        public ItemStack getStackInSlotOnClosing(int slot) {
            return null;
        }

        @Override
        public String getInventoryName() {
            return data.getInventoryName();
        }

        @Override
        public boolean hasCustomInventoryName() {
            return data.hasCustomInventoryName();
        }

        @Override
        public int getInventoryStackLimit() {
            return data.getInventoryStackLimit();
        }

        @Override
        public void markDirty() {
            data.markDirty();
            host.changed();
        }

        @Override
        public boolean isUseableByPlayer(EntityPlayer player) {
            return false;
        }

        @Override
        public void openInventory() {}

        @Override
        public void closeInventory() {}

        @Override
        public boolean isItemValidForSlot(int slot, ItemStack value) {
            return data.isItemValidForSlot(slot, value);
        }
    }
}
