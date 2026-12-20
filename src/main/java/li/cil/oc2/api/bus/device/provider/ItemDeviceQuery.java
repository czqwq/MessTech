/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.provider;

import java.util.Optional;

import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import li.cil.oc2.api.bus.device.vm.ArchitectureType;

/** An installed item on a computer or robot. */
public interface ItemDeviceQuery {

    Optional<ArchitectureType> getArchitectureType();

    Optional<TileEntity> getContainerBlockEntity();

    Optional<Entity> getContainerEntity();

    /** The installed stack. Mutate its NBT only on the server thread and call {@link #markDirty()}. */
    ItemStack getItemStack();

    int getSlot();

    void markDirty();
}
