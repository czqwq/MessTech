/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device;

import net.minecraft.nbt.NBTTagCompound;

/** A device supplied by an installed card or robot module. Its item stack carries persistent state. */
public interface ItemDevice extends Device {

    /** Write portable, non-sensitive state. The tag belongs to this provider and is copied into the item. */
    default void exportToItemStack(NBTTagCompound tag) {}

    /** Restore the tag written by {@link #exportToItemStack(NBTTagCompound)} for this provider. */
    default void importFromItemStack(NBTTagCompound tag) {}
}
