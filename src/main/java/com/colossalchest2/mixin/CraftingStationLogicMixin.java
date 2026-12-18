package com.colossalchest2.mixin;

import java.lang.ref.WeakReference;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.colossalchest2.ChestTile;
import com.colossalchest2.CoreTile;
import com.colossalchest2.StationInventory;

import tconstruct.tools.logic.CraftingStationLogic;

@Mixin(value = CraftingStationLogic.class, remap = false)
public abstract class CraftingStationLogicMixin {

    @Shadow
    public WeakReference<IInventory> chest;

    @Shadow
    private boolean isBlacklisted(Class<? extends TileEntity> type) {
        throw new AssertionError();
    }

    // TiC keeps only weak references until the container creates its ChestSlots.
    @Unique
    private StationInventory colossalchests2$pending;

    @Redirect(
        method = "getGuiContainer",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/World;getTileEntity(III)Lnet/minecraft/tileentity/TileEntity;",
            remap = true),
        require = 1)
    private TileEntity colossalchests2$adjacent(World world, int x, int y, int z) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof ChestTile member) || chest != null) return tile;
        CoreTile core = member.core();
        if (core == null || !core.isFormed() || isBlacklisted(member.getClass())) return null;
        return colossalchests2$pending = new StationInventory(member, core, core.getSlotCount());
    }

    @Inject(method = "writeInventoryReference", at = @At("HEAD"), require = 1)
    private static void colossalchests2$identify(NBTTagCompound data, String key, WeakReference<IInventory> ref,
        CallbackInfo ci) {
        if ("Chest".equals(key) && ref != null && ref.get() instanceof StationInventory)
            data.setBoolean("ColossalChests2", true);
    }

    @Inject(method = "readInventoryReference", at = @At("HEAD"), cancellable = true, require = 1)
    private void colossalchests2$client(NBTTagCompound data, String key,
        CallbackInfoReturnable<WeakReference<IInventory>> cir) {
        if (!"Chest".equals(key) || !data.getBoolean("ColossalChests2")) return;
        int[] pos = data.getIntArray(key);
        if (pos.length != 3) return;
        // Build the same slots even if the neighbouring chunk hasn't arrived yet.
        World world = ((CraftingStationLogic) (Object) this).getWorldObj();
        colossalchests2$pending = new StationInventory(world, pos, data.getIntArray("FirstSlots").length);
        cir.setReturnValue(new WeakReference<>(colossalchests2$pending));
    }

    @Inject(method = "getGuiContainer", at = @At("RETURN"), require = 1)
    private void colossalchests2$release(InventoryPlayer player, World world, int x, int y, int z,
        CallbackInfoReturnable<Container> cir) {
        colossalchests2$pending = null;
    }
}
