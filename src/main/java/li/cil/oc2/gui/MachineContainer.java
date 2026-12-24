/* SPDX-License-Identifier: MIT */

package li.cil.oc2.gui;

import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.net.Session;
import li.cil.oc2.robot.RobotEntity;

/** Container slots are in the VM's physical order, independent of their mainboard positions. */
public final class MachineContainer extends Session {

    public static final int COMPUTER_INVENTORY = 0;
    public static final int COMPUTER_TERMINAL = 1;
    public static final int ROBOT_INVENTORY = 2;
    public static final int ROBOT_TERMINAL = 3;
    public static final int REMOTE_TERMINAL = 4;
    public static final int KEYBOARD = 5;
    public static final int REMOTE_TERMINAL_SETTINGS = 6;

    public static final int PANEL_X = 19;
    public static final int BOARD_Y = 19;
    public static final int CARGO_X = PANEL_X + 115;
    public static final int PLAYER_Y = 115;
    private static final int PLAYER_SLOTS = 36;
    private static final int FLUID_ID_LOW = 16;
    private static final int FLUID_ID_HIGH = 17;
    private static final int FLUID_AMOUNT = 18;
    private static final int EXTERNAL_FLASH = 19;

    private final int hardwareSlots;
    private final int firstPlayerSlot;
    private int fluidId;
    private int fluidAmount;
    private boolean externalFlash;

    private MachineContainer(EntityPlayer player, DeviceTile peripheral) {
        super(player, peripheral);
        hardwareSlots = firstPlayerSlot = 0;
    }

    private MachineContainer(EntityPlayer player, MachineHost host, boolean terminal) {
        super(player, host, terminal);
        if (terminal) {
            hardwareSlots = firstPlayerSlot = 0;
            return;
        }

        boolean robot = host.robot();
        hardwareSlots = robot ? 12 : 14;
        // Never mutate a client's live hardware / invoke its VM callbacks for S2FPacketSetSlot updates.
        IInventory devices = player.worldObj.isRemote ? new InventoryBasic("oc2", false, hardwareSlots)
            : host.hardware();
        int x = boardX() + 1;
        int y = BOARD_Y + 1;
        socket(devices, "cpu", x + 26, y + 32);
        for (int i = 0; i < 4; i++) socket(devices, "memory", x + 26 + i * 18, y + 4);
        for (int i = 0; i < (robot ? 1 : 4); i++) {
            socket(devices, "hard_drive", x + 62 + i % 2 * 18, y + 40 + i / 2 * 18);
        }
        if (robot) socket(devices, "floppy", x + 80, y + 40);
        socket(devices, "flash_memory", x + 26, y + 58);
        for (int i = 0; i < 4; i++) socket(devices, robot ? "robot_module" : "card", x, y + 4 + i * 18);
        if (robot) {
            IInventory cargo = player.worldObj.isRemote ? new InventoryBasic("oc2", false, 12) : host.robotCargo();
            for (int i = 0; i < 12; i++) {
                cargoSlot(cargo, i, CARGO_X + 1 + i % 3 * 18, BOARD_Y + 1 + i / 3 * 18);
            }
        }
        firstPlayerSlot = inventorySlots.size();
        for (int i = 0; i < PLAYER_SLOTS; i++) {
            int row = i / 9;
            addSlotToContainer(
                new Slot(
                    player.inventory,
                    (i + 9) % PLAYER_SLOTS,
                    PANEL_X + 8 + i % 9 * 18,
                    PLAYER_Y + 1 + row * 18 + (row == 3 ? 4 : 0)));
        }
        // The equipment slot is independent of robot.select() and the twelve cargo slots.
        // Append it after the hotbar so add-ons can keep their existing slot numbers.
        if (robot) {
            IInventory tool = player.worldObj.isRemote ? new InventoryBasic("oc2", false, 1)
                : ((RobotEntity) host).robotTool();
            cargoSlot(tool, 0, x + 80, y + 58);
        }
    }

    private void cargoSlot(IInventory cargo, int index, int x, int y) {
        addSlotToContainer(new Slot(cargo, index, x, y) {

            @Override
            public boolean isItemValid(ItemStack stack) {
                return stack != null && !"robot".equals(Content.id(stack))
                    && inventory.isItemValidForSlot(getSlotIndex(), stack);
            }
        });
    }

    public Slot toolSlot() {
        return mode() == ROBOT_INVENTORY ? getSlot(firstPlayerSlot + PLAYER_SLOTS) : null;
    }

    public static MachineContainer open(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == REMOTE_TERMINAL_SETTINGS) id = REMOTE_TERMINAL;
        if (player.worldObj != world || id < COMPUTER_INVENTORY || id > KEYBOARD) return null;
        if (id == ROBOT_INVENTORY || id == ROBOT_TERMINAL) {
            if (!(world.getEntityByID(x) instanceof RobotEntity robot) || robot.isDead
                || (!world.isRemote && !robot.canUse(player))) return null;
            return new MachineContainer(player, robot, id == ROBOT_TERMINAL);
        }
        if (!world.blockExists(x, y, z) || !(world.getTileEntity(x, y, z) instanceof DeviceTile tile)
            || tile.isInvalid()
            || (!world.isRemote && !tile.canUse(player))) return null;
        if (id == REMOTE_TERMINAL || id == KEYBOARD) {
            if (!(id == REMOTE_TERMINAL ? "terminal" : "keyboard").equals(tile.kind())) return null;
            if (id == KEYBOARD && !world.isRemote && tile.keyboardBlocked()) return null;
            return new MachineContainer(player, tile);
        }
        if (!(tile instanceof MachineHost computer) || computer.robot()) return null;
        return new MachineContainer(player, computer, id == COMPUTER_TERMINAL);
    }

    @Override
    public boolean canDragIntoSlot(Slot slot) {
        // Vanilla rewrites occupied slots during a drag even if the stack limit is already reached.
        // Replacing a card with a copy of the cursor stack would discard the device's live state.
        return !(slot instanceof Socket) || !powered() && !slot.getHasStack();
    }

    private boolean isCardSlot(int index) {
        return index >= (host.robot() ? 8 : 10) && index < hardwareSlots;
    }

    public int boardX() {
        return PANEL_X + (host.robot() ? 7 : 36);
    }

    public int hardwareSlots() {
        return hardwareSlots;
    }

    private void socket(IInventory inventory, String type, int x, int y) {
        addSlotToContainer(new Socket(inventory, inventorySlots.size(), type, x, y));
    }

    public final class Socket extends Slot {

        public final String type;

        private Socket(IInventory devices, int index, String type, int x, int y) {
            super(devices, index, x, y);
            this.type = type;
        }

        @Override
        public int getSlotStackLimit() {
            return 1;
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            return !powered() && Content.accepts(host.robot(), getSlotIndex(), stack);
        }

        @Override
        public boolean canTakeStack(EntityPlayer player) {
            return !powered();
        }
    }

    @Override
    public ItemStack slotClick(int slotId, int button, int click, EntityPlayer player) {
        if (firstPlayerSlot == 0 || slotId >= inventorySlots.size()
            || (!player.worldObj.isRemote && !canInteractWith(player))) return null;
        if (slotId < 0 && !(slotId == -999 && (click == 0 || click == 1 || (click == 5 && func_94532_c(button) != 1))))
            return null;
        if (slotId >= 0 && slotId < hardwareSlots) {
            if (powered()) return null;
            // Vanilla's hotbar-swap path ignores Slot.getSlotStackLimit() on insertion.
            if (click == 2 && button >= 0 && button < 9 && !getSlot(slotId).getHasStack()) {
                ItemStack hotbar = player.inventory.getStackInSlot(button);
                if (hotbar != null && hotbar.stackSize > 1) return null;
            }
        }
        // A hotbar swap copies before removing. Double-click collection starts anywhere in the
        // container and compares tags before calling decrStackSize. Shift-click saves in transferStackInSlot.
        if (!player.worldObj.isRemote && click != 1
            && click != 5
            && !powered()
            && (click == 6 || isCardSlot(slotId) && getSlot(slotId).getHasStack())) {
            host.saveInstalledDevices();
        }
        return super.slotClick(slotId, button, click, player);
    }

    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (index < 0 || index >= inventorySlots.size() || (!player.worldObj.isRemote && !canInteractWith(player)))
            return null;
        Slot source = getSlot(index);
        if (!source.getHasStack() || !source.canTakeStack(player)) return null;
        if (!player.worldObj.isRemote && isCardSlot(index)) host.saveInstalledDevices();
        ItemStack stack = source.getStack();
        ItemStack before = stack.copy();
        if (index < firstPlayerSlot || index >= firstPlayerSlot + PLAYER_SLOTS) {
            // Shift-click never equips an item, even if cargo or the player's inventory is full.
            mergeItemStack(stack, firstPlayerSlot, firstPlayerSlot + PLAYER_SLOTS, true);
        } else {
            insertFromPlayer(stack, inventorySlots, hardwareSlots, firstPlayerSlot);
        }
        if (stack.stackSize == before.stackSize) return null;
        if (stack.stackSize == 0) source.putStack(null);
        else source.onSlotChanged();
        source.onPickupFromSlot(player, stack);
        return before;
    }

    // 1.7.10's mergeItemStack merges into occupied slots without checking their type or size limit.
    // Only the range before the player's inventory is eligible. The equipment slot is after the hotbar.
    static void insertFromPlayer(ItemStack stack, List<Slot> slots, int hardwareSlots, int firstPlayerSlot) {
        for (int i = 0; i < hardwareSlots && stack.stackSize > 0; i++) {
            Slot socket = slots.get(i);
            if (!socket.getHasStack() && socket.isItemValid(stack)) socket.putStack(stack.splitStack(1));
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int i = hardwareSlots; i < firstPlayerSlot && stack.stackSize > 0; i++) {
                Slot slot = slots.get(i);
                if (!slot.isItemValid(stack)) continue;
                int limit = Math.min(stack.getMaxStackSize(), slot.getSlotStackLimit());
                ItemStack target = slot.getStack();
                if (pass == 0 && target != null
                    && target.isItemEqual(stack)
                    && ItemStack.areItemStackTagsEqual(target, stack)) {
                    // Modded items can derive their own limit from damage or NBT.
                    limit = Math.min(limit, target.getMaxStackSize());
                    if (target.stackSize >= limit) continue;
                    int count = Math.min(stack.stackSize, limit - target.stackSize);
                    target.stackSize += count;
                    stack.stackSize -= count;
                    slot.onSlotChanged();
                } else if (pass == 1 && target == null && limit > 0) {
                    slot.putStack(stack.splitStack(Math.min(stack.stackSize, limit)));
                }
            }
        }
    }

    @Override
    public void detectAndSendChanges() {
        if (!isCurrent()) return;
        super.detectAndSendChanges();
        if (hardwareSlots == 0 || host.world().isRemote || crafters.isEmpty()) return;
        if (mode() == COMPUTER_INVENTORY) {
            // External drives may supply boot firmware. Only share the presence of a cartridge with the GUI.
            boolean present = false;
            for (DeviceTile device : host.peripherals()) {
                if (!device.isInvalid() && "flash_drive".equals(device.kind())
                    && device.driveInventory()
                        .getStackInSlot(0) != null) {
                    present = true;
                    break;
                }
            }
            if (present != externalFlash) {
                externalFlash = present;
                for (ICrafting listener : crafters)
                    listener.sendProgressBarUpdate(this, EXTERNAL_FLASH, present ? 1 : 0);
            }
            return;
        }
        FluidStack fluid = ((RobotEntity) host).tank()
            .getFluid();
        int id = fluid == null ? 0 : fluid.getFluidID();
        int amount = fluid == null ? 0 : fluid.amount;
        if (id == fluidId && amount == fluidAmount) return;
        // Forge fluid ids can exceed a signed short. Robot tank capacity fits one unsigned word.
        for (ICrafting listener : crafters) {
            listener.sendProgressBarUpdate(this, FLUID_ID_LOW, id & 0xFFFF);
            listener.sendProgressBarUpdate(this, FLUID_ID_HIGH, id >>> 16);
            listener.sendProgressBarUpdate(this, FLUID_AMOUNT, amount);
        }
        fluidId = id;
        fluidAmount = amount;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void updateProgressBar(int id, int value) {
        switch (id) {
            case FLUID_ID_LOW -> fluidId = (fluidId & 0xFFFF0000) | (value & 0xFFFF);
            case FLUID_ID_HIGH -> fluidId = (fluidId & 0xFFFF) | (value << 16);
            case FLUID_AMOUNT -> fluidAmount = value & 0xFFFF;
            case EXTERNAL_FLASH -> externalFlash = value != 0;
            default -> super.updateProgressBar(id, value);
        }
    }

    public boolean hasExternalFlash() {
        return externalFlash;
    }

    public FluidStack tankContents() {
        if (fluidAmount == 0) return null;
        Fluid fluid = FluidRegistry.getFluid(fluidId);
        return fluid == null ? null : new FluidStack(fluid, fluidAmount);
    }
}
