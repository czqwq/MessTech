/* SPDX-License-Identifier: MIT */

package li.cil.oc2.integration.drivers;

import java.util.UUID;

import net.minecraftforge.common.util.ForgeDirection;

/**
 * One external face discovered by the OC2 bus. This value also exists without OpenComputers installed. The side
 * belongs to the target block, i.e. it points back to the interface on the cable.
 */
public record DriverTarget(int x, int y, int z, ForgeDirection side, UUID id) {}
