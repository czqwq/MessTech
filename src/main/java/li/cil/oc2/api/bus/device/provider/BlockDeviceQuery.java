/* SPDX-License-Identifier: MIT */

package li.cil.oc2.api.bus.device.provider;

import java.util.Optional;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.api.bus.device.vm.ArchitectureType;

/** The loaded target of a bus interface. The queried side is on the target block, in world space. */
public interface BlockDeviceQuery {

    Optional<ArchitectureType> getArchitectureType();

    WorldServer getLevel();

    ChunkCoordinates getQueryPosition();

    ForgeDirection getQuerySide();

    /** The original tile, or null for blocks without a tile entity. */
    TileEntity getBlockEntity();

    /** Re-check the loaded target and Forge protection from the server thread. */
    boolean canAccess();
}
