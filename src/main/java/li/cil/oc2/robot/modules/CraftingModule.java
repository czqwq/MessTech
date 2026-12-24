/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot.modules;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerDestroyItemEvent;

import cpw.mods.fml.common.FMLCommonHandler;
import li.cil.oc2.Content;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.robot.RobotEntity;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.storage.MediaState;

@IODeviceDescription(name = "CRFTNG")
public final class CraftingModule extends RobotModule {

    private static final int GRID_SIZE = 9;

    CraftingModule(RobotEntity robot, int slot) {
        super(robot, slot);
    }

    @RpcMethod(energy = 1)
    public int craft() {
        return craft(1);
    }

    /** OC1 compatibility. Count is a requested number of output items, not a number of recipes. */
    @RpcMethod(energy = 1, parameters = "count")
    public int craft(int count) {
        IInventory inventory = cargo();
        InventoryCrafting grid = new InventoryCrafting(new Container() {

            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return false;
            }
        }, 3, 3);

        int made = 0;
        ItemStack first = null;
        while (made < Math.min(count, 64)) {
            boolean empty = true;
            for (int i = 0; i < GRID_SIZE; i++) {
                ItemStack stack = copy(inventory.getStackInSlot(i));
                grid.setInventorySlotContents(i, stack);
                if (stack != null) empty = false;
            }
            if (empty) break;
            ItemStack result = copy(
                CraftingManager.getInstance()
                    .findMatchingRecipe(grid, server()));
            if (result == null || result.getItem() == null) break;
            if (first == null) first = result.copy();
            else if (!same(first, result)) break;
            int crafted = craftOnce(inventory, grid, result, made > 0);
            if (crafted == 0) break;
            made += crafted;
        }
        return made;
    }

    private int craftOnce(IInventory inventory, InventoryCrafting grid, ItemStack result, boolean extra) {
        int start = Math.max(robot.selectedSlot(), GRID_SIZE);
        int end = inventory.getSizeInventory();
        Cargo plan = new Cargo(inventory);
        if (!plan.fits(result, GRID_SIZE, end, start)) return 0;
        List<ItemStack> destroyed = new ArrayList<>();

        // Work on copies. A rejected craft must leave the entire input grid, tools and output row untouched.
        for (int slot = 0; slot < GRID_SIZE; slot++) {
            ItemStack input = copy(inventory.getStackInSlot(slot));
            if (input == null) continue;
            ItemStack consumed = input.splitStack(1);
            plan.set(slot, input);
            if (!consumed.getItem()
                .hasContainerItem(consumed)) continue;
            ItemStack remainder = copy(
                consumed.getItem()
                    .getContainerItem(consumed));
            if (remainder == null) continue;
            if (remainder.isItemStackDamageable() && remainder.getItemDamage() > remainder.getMaxDamage()) {
                destroyed.add(remainder);
                continue;
            }
            remainder = plan.insertRange(remainder, slot, slot + 1, slot);
            if (remainder != null && plan.insertRange(remainder, GRID_SIZE, end, start) != null) return 0;
        }
        if (!plan.fits(result, GRID_SIZE, end, start)) return 0;
        if (extra && !robot.consumeEnergy(1, false)) return 0;

        // Listeners receive a mutable grid. Only the original cargo inputs may identify a disk to retire.
        IInventory mediaInputs = Content.media(Content.id(result)) ? copyGrid(inventory) : null;
        RobotPlayer player = actor();
        boolean committed = false;
        try {
            FMLCommonHandler.instance()
                .firePlayerCraftingEvent(player, result, grid);
            if (result.stackSize <= 0 || result.getItem() == null) return 0;
            WorldServer world = server();
            result.onCrafting(world, player, result.stackSize);
            if (!commitResult(plan, result, start, end)) return 0;
            committed = true;
            if (mediaInputs != null) MediaState.crafted(world, mediaInputs, result);
            for (ItemStack tool : destroyed) MinecraftForge.EVENT_BUS.post(new PlayerDestroyItemEvent(player, tool));
            return result.stackSize;
        } finally {
            // Crafting listeners may give the player by-products or mutate the result. Only keep
            // by-products if the inputs were actually consumed and the final output fit.
            player.finish(robot, start, committed);
        }
    }

    static IInventory copyGrid(IInventory inventory) {
        IInventory snapshot = new InventoryBasic("oc2.crafting", false, GRID_SIZE);
        for (int i = 0; i < GRID_SIZE; i++) snapshot.setInventorySlotContents(i, copy(inventory.getStackInSlot(i)));
        return snapshot;
    }

    static boolean commitResult(Cargo plan, ItemStack result, int start, int end) {
        return result.stackSize > 0 && result.getItem() != null
            && plan.insertRange(result, GRID_SIZE, end, start) == null
            && plan.commit();
    }

    @IOCallback(value = 1, energy = 1)
    public void craft(IOOutputStream out) throws IOException {
        out.writeU8(craft());
    }
}
