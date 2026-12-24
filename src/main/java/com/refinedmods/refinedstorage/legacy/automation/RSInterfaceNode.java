package com.refinedmods.refinedstorage.legacy.automation;

import static net.minecraftforge.fluids.FluidContainerRegistry.BUCKET_VOLUME;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidTankInfo;
import net.minecraftforge.fluids.IFluidHandler;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.storage.Actor;
import com.refinedmods.refinedstorage.api.storage.root.RootStorage;
import com.refinedmods.refinedstorage.legacy.RSFluids;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.external.RSExternal;
import com.refinedmods.refinedstorage.legacy.menu.RSContainer;

/**
 * An interface owns its exported resources, not just a view into network storage. The upper nine slots hold
 * the configured stock, the lower nine accept inbound resources. Each slot contains an item stack OR a tank.
 */
public final class RSInterfaceNode extends RSNode implements IFluidHandler {

    public static final int CAPACITY = 16 * BUCKET_VOLUME;
    private static final String FLUIDS = "InterfaceTanks";
    private static final int EXPORTS = 9;
    private static final Actor EXPOSED_INTERFACE = () -> "Refined Storage Interface";
    private final FluidStack[] buffers = new FluidStack[EXPORTS * 2];
    private boolean balancing;
    private Actor actor = RSAutomation.MACHINE;

    public RSInterfaceNode() {
        this("interface");
    }

    public RSInterfaceNode(String id) {
        super(id);
    }

    /** ForgeStorage must not let two externally exposed interfaces feed each other during balancing. */
    public static boolean isBalancingTransfer(Actor actor) {
        return actor == EXPOSED_INTERFACE;
    }

    @Override
    public boolean canInsertItem(int index, ItemStack stack, int side) {
        return !balancing && !isInvalid() && super.canInsertItem(index, stack, side);
    }

    @Override
    public boolean canExtractItem(int index, ItemStack stack, int side) {
        return !balancing && !isInvalid() && super.canExtractItem(index, stack, side);
    }

    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        if (index >= 0 && index < buffers.length && buffers[index] != null) return false;
        return super.isItemValidForSlot(index, stack);
    }

    /** Snapshot for the menu. Callers must never receive the mutable contents of a real tank. */
    public FluidStack contents(int index) {
        if (index < 0 || index >= buffers.length || buffers[index] == null) return null;
        return buffers[index].copy();
    }

    void balance() {
        if (balancing) return;
        balancing = true;
        try {
            actor = RSExternal.exposed(this) ? EXPOSED_INTERFACE : RSAutomation.MACHINE;
            RootStorage storage = network.storage();
            for (int i = EXPORTS; i < buffers.length; i++) {
                if (!online() || network.storage() != storage) return;
                RSKey key = resource(i);
                if (key != null) sendToStorage(storage, i, key, amount(i));
            }
            for (int i = 0; i < EXPORTS; i++) {
                if (!online() || network.storage() != storage) return;
                stock(storage, i);
            }
        } finally {
            actor = RSAutomation.MACHINE;
            balancing = false;
        }
    }

    private RSKey resource(int slot) {
        if (buffers[slot] != null) return RSKey.of(buffers[slot]);
        ItemStack stack = getStackInSlot(slot);
        return stack == null || stack.stackSize <= 0 ? null : RSKey.of(stack);
    }

    private int amount(int slot) {
        if (buffers[slot] != null) return buffers[slot].amount;
        ItemStack stack = getStackInSlot(slot);
        return stack == null ? 0 : stack.stackSize;
    }

    private void replace(int slot, RSKey key, int amount) {
        if (key.isFluid()) {
            buffers[slot] = amount > 0 ? key.fluid(amount) : null;
            markDirty();
        } else {
            setInventorySlotContents(slot, amount > 0 ? key.item(amount) : null);
        }
    }

    private void sendToStorage(RootStorage storage, int slot, RSKey key, int surplus) {
        if (surplus <= 0) return;
        int inserted = (int) storage.insert(key, surplus, Action.EXECUTE, actor);
        if (inserted > 0) replace(slot, key, amount(slot) - inserted);
        if (slot < EXPORTS) {
            RSAutomation.result(this, slot, inserted < surplus ? RSAutomation.RETURN_BLOCKED : RSAutomation.OK);
        }
    }

    private static int limit(RSKey key) {
        return key.isFluid() ? CAPACITY : Math.min(64, key.limit());
    }

    private void stock(RootStorage storage, int slot) {
        RSKey want = filters[slot];
        RSKey got = want != null && (want.sameItem(getStackInSlot(slot)) || want.sameFluid(buffers[slot])) ? want
            : resource(slot);
        int current = amount(slot);
        if (got != null && (want == null || !want.matches(got, config.getBoolean("fuzzy")))) {
            sendToStorage(storage, slot, got, current);
            return;
        }
        if (want == null || got == null && current > 0) {
            RSAutomation.result(this, slot, RSAutomation.OK);
            return;
        }
        RSKey key = got != null ? got : want;
        int desired = (int) Math.min(limit(key), Math.max(1L, amounts[slot]));
        if (current > desired) {
            sendToStorage(storage, slot, key, current - desired);
            return;
        }
        if (current == desired) {
            RSAutomation.result(this, slot, RSAutomation.OK);
            return;
        }
        // A fuzzy filter may pick a different variant only on an empty slot. Never merge unlike tags.
        if (got == null) {
            for (RSKey candidate : RSAutomation.candidates(this, want)) {
                if (restock(storage, slot, candidate, 0, Math.min(desired, limit(candidate)))) return;
            }
        } else if (restock(storage, slot, got, current, desired - current)) return;
        RSAutomation.request(this, slot, key, desired - current);
    }

    private boolean restock(RootStorage storage, int slot, RSKey key, int current, int need) {
        if (need <= 0) return false;
        int extracted = (int) storage.extract(key, need, Action.EXECUTE, actor);
        if (extracted <= 0) return false;
        replace(slot, key, current + extracted);
        RSAutomation.result(this, slot, RSAutomation.OK);
        return true;
    }

    @Override
    public int fill(ForgeDirection from, FluidStack resource, boolean doFill) {
        if (resource == null || resource.amount <= 0 || balancing || isInvalid()) return 0;
        int transferred = 0;
        // Top up existing tanks before claiming any empty slot.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = EXPORTS; i < buffers.length && transferred < resource.amount; i++) {
                if ((buffers[i] == null) != (pass == 1)) continue;
                transferred += offer(i, resource, resource.amount - transferred, doFill);
            }
        }
        if (doFill && transferred > 0) markDirty();
        return transferred;
    }

    private int offer(int slot, FluidStack resource, int amount, boolean execute) {
        if (slot < EXPORTS || getStackInSlot(slot) != null) return 0;
        FluidStack current = buffers[slot];
        if (current != null && !current.isFluidEqual(resource)) return 0;
        int present = current == null ? 0 : current.amount;
        int put = Math.min(amount, CAPACITY - present);
        if (put > 0 && execute) buffers[slot] = new FluidStack(resource, present + put);
        return put;
    }

    @Override
    public FluidStack drain(ForgeDirection from, FluidStack resource, boolean doDrain) {
        if (resource == null || resource.amount <= 0 || balancing || isInvalid()) return null;
        int transferred = 0;
        for (int i = 0; i < EXPORTS && transferred < resource.amount; i++) {
            if (!resource.isFluidEqual(buffers[i])) continue;
            int take = Math.min(resource.amount - transferred, buffers[i].amount);
            if (doDrain) remove(i, take);
            transferred += take;
        }
        if (doDrain && transferred > 0) markDirty();
        return transferred > 0 ? new FluidStack(resource, transferred) : null;
    }

    @Override
    public FluidStack drain(ForgeDirection from, int maxDrain, boolean doDrain) {
        if (maxDrain <= 0) return null;
        for (int i = 0; i < EXPORTS; i++) {
            if (buffers[i] != null) return drain(from, new FluidStack(buffers[i], maxDrain), doDrain);
        }
        return null;
    }

    private void remove(int slot, int amount) {
        buffers[slot].amount -= amount;
        if (buffers[slot].amount <= 0) buffers[slot] = null;
    }

    @Override
    public boolean canFill(ForgeDirection from, Fluid fluid) {
        if (balancing || isInvalid()) return false;
        for (int i = EXPORTS; i < buffers.length; i++) {
            if (getStackInSlot(i) != null) continue;
            FluidStack stored = buffers[i];
            if (stored == null || (stored.amount < CAPACITY && (fluid == null || fluid == stored.getFluid()))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canDrain(ForgeDirection from, Fluid fluid) {
        if (balancing || isInvalid()) return false;
        for (int i = 0; i < EXPORTS; i++) {
            if (buffers[i] != null && (fluid == null || fluid == buffers[i].getFluid())) return true;
        }
        return false;
    }

    @Override
    public FluidTankInfo[] getTankInfo(ForgeDirection from) {
        List<FluidTankInfo> tanks = new ArrayList<>(buffers.length);
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] != null || (i >= EXPORTS && getStackInSlot(i) == null)) {
                tanks.add(new FluidTankInfo(contents(i), CAPACITY));
            }
        }
        return tanks.toArray(new FluidTankInfo[0]);
    }

    /** Menu interaction, after server-side permission checks. Convert exactly one cursor container. */
    public boolean interact(int slot, EntityPlayer player) {
        if (slot < 0 || slot >= buffers.length || player.worldObj.isRemote || balancing || isInvalid()) return false;
        ItemStack cursor = player.inventory.getItemStack();
        if (cursor == null || cursor.stackSize != 1) return false;
        FluidStack held = RSFluids.contained(cursor);
        ItemStack result;
        if (held != null) {
            result = RSFluids.empty(cursor);
            if (result == null || !RSContainer.fitsVanilla(result)
                || held.amount <= 0
                || offer(slot, held, held.amount, false) != held.amount) return false;
            offer(slot, held, held.amount, true);
        } else {
            FluidStack available = contents(slot);
            if (available == null) return false;
            result = RSFluids.fill(cursor, available);
            if (result == null || !RSContainer.fitsVanilla(result)) return false;
            FluidStack filled = RSFluids.contained(result);
            if (filled == null || filled.amount <= 0 || !buffers[slot].containsFluid(filled)) return false;
            remove(slot, filled.amount);
        }
        player.inventory.setItemStack(result);
        player.inventory.markDirty();
        markDirty();
        return true;
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        writeFluids(tag);
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        readFluids(tag);
    }

    void writeFluids(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] == null) continue;
            NBTTagCompound entry = buffers[i].copy()
                .writeToNBT(new NBTTagCompound());
            entry.setByte("Slot", (byte) i);
            list.appendTag(entry);
        }
        if (list.tagCount() > 0) tag.setTag(FLUIDS, list);
    }

    void readFluids(NBTTagCompound tag) {
        java.util.Arrays.fill(buffers, null);
        NBTTagList list = tag.getTagList(FLUIDS, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            int slot = entry.getByte("Slot");
            if (!entry.hasKey("Slot", 1) || slot < 0
                || slot >= buffers.length
                || getStackInSlot(slot) != null
                || buffers[slot] != null) continue;
            FluidStack fluid = FluidStack.loadFluidStackFromNBT(entry);
            if (fluid != null && fluid.amount > 0 && fluid.amount <= CAPACITY) buffers[slot] = fluid.copy();
        }
    }
}
