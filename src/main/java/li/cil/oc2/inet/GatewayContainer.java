/* SPDX-License-Identifier: MIT */

package li.cil.oc2.inet;

import java.util.Arrays;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.block.DeviceTile;

/** Container-bound configuration. The only player-controlled value is the virtual LAN address. */
public final class GatewayContainer extends Container {

    public static final int DISABLED = 0;
    public static final int NO_POWER = 1;
    public static final int UNAVAILABLE = 2;
    public static final int READY = 3;
    public static final int SAVED = 1;
    public static final int RETRY = 2;
    private static final int STATUS = 0;
    private static final int ENERGY = 1;
    private static final int CAPACITY = 3;
    private static final int ADDRESS = 5;
    private static final int RESULT = 7;

    private final DeviceTile tile;
    private final EntityPlayer owner;
    private final int[] fields = new int[7];
    private int next;
    private int pending;
    private int result;

    private GatewayContainer(EntityPlayer player, DeviceTile tile) {
        this.owner = player;
        this.tile = tile;
        if (player.worldObj.isRemote) {
            int address = InternetGateway.address(tile);
            fields[ADDRESS] = address & 65535;
            fields[ADDRESS + 1] = address >>> 16;
        } else {
            Arrays.fill(fields, -1);
        }
    }

    public static GatewayContainer open(EntityPlayer player, World world, int x, int y, int z) {
        if (player.worldObj != world || !world.blockExists(x, y, z)
            || !(world.getTileEntity(x, y, z) instanceof DeviceTile tile)
            || !"internet_gateway".equals(tile.kind())
            || tile.isInvalid()) return null;
        if (!world.isRemote && !tile.canUse(player)) return null;
        return new GatewayContainer(player, tile);
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        World world = tile.getWorldObj();
        return player == owner && !player.isDead
            && world != null
            && player.worldObj == world
            && !tile.isInvalid()
            && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
            && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile
            && tile.canUse(player)
            && player.getDistanceSq(tile.xCoord + 0.5, tile.yCoord + 0.5, tile.zCoord + 0.5) <= 64;
    }

    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        return null;
    }

    @Override
    public boolean enchantItem(EntityPlayer player, int action) {
        // Vanilla C11 carries one signed byte per action. Its upper three bits identify the
        // nibble and the lower four encode its value. Never apply partial or reordered updates.
        if (player.openContainer != this || player.worldObj.isRemote
            || !canInteractWith(player)
            || action < 0
            || action > 127) return false;
        int index = action >>> 4;
        if (index == 0) {
            pending = 0;
            next = 0;
        }
        if (index != next) {
            next = 0;
            return false;
        }
        pending = (pending << 4) | (action & 15);
        if (++next != 8) return true;
        next = 0;
        boolean accepted = pending == InternetGateway.address(tile) || InternetGateway.setAddress(tile, pending);
        for (ICrafting listener : crafters) listener.sendProgressBarUpdate(this, RESULT, accepted ? SAVED : RETRY);
        return accepted;
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (owner.worldObj.isRemote || crafters.isEmpty() || !canInteractWith(owner)) return;
        int status = DISABLED;
        if (InternetGateway.configured()) {
            if (!InternetGateway.pay(tile, true)) status = NO_POWER;
            else status = tile.active() ? READY : UNAVAILABLE;
        }
        sync(STATUS, status);
        syncInt(ADDRESS, InternetGateway.address(tile));
        if (fields[ENERGY] == -1 || tile.getWorldObj()
            .getTotalWorldTime() % 5 == 0) {
            syncInt(ENERGY, tile.energy());
            syncInt(CAPACITY, tile.energyCapacity());
        }
    }

    private void syncInt(int index, int value) {
        sync(index, value & 65535);
        sync(index + 1, value >>> 16);
    }

    private void sync(int index, int value) {
        if (fields[index] == value) return;
        fields[index] = value;
        for (ICrafting listener : crafters) listener.sendProgressBarUpdate(this, index, value);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void updateProgressBar(int index, int value) {
        if (index == RESULT) result = value;
        else if (index >= 0 && index < fields.length) fields[index] = value & 65535;
    }

    public int takeResult() {
        int value = result;
        result = 0;
        return value;
    }

    public int address() {
        return fields[ADDRESS] | (fields[ADDRESS + 1] << 16);
    }

    public int energy() {
        return fields[ENERGY] | (fields[ENERGY + 1] << 16);
    }

    public int capacity() {
        return fields[CAPACITY] | (fields[CAPACITY + 1] << 16);
    }

    public int status() {
        return fields[STATUS];
    }
}
