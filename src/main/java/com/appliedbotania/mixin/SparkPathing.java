package com.appliedbotania.mixin;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.appliedbotania.channel.SparkBridge;

import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.pathfinding.PathingCalculation;

@Mixin(value = PathingCalculation.class, remap = false)
abstract class SparkPathing {

    // Keep UNKNOWN for physical neighbour discovery. Only the controller allocator sees the assigned face.
    @Redirect(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/me/GridConnection;getDirection(Lappeng/api/networking/IGridNode;)Lnet/minecraftforge/common/util/ForgeDirection;"),
        require = 2)
    private ForgeDirection appliedbotania$face(GridConnection link, IGridNode controller) {
        if (link.getOtherSide(controller)
            .getMachine() instanceof SparkBridge.Port port) return port.face;
        return link.getDirection(controller);
    }
}
