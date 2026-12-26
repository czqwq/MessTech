package com.MessTech.client.render;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import tectech.thing.block.TileEntityEyeOfHarmony;

/** Use TecTech's registered renderer with a client-only tile. No render block or remote chunk ticket is needed. */
@SideOnly(Side.CLIENT)
public final class MTTardisRenderer {

    private static final Map<IGregTechTileEntity, TileEntityEyeOfHarmony> ACTIVE = new WeakHashMap<>();

    public static void init() {
        MinecraftForge.EVENT_BUS.register(new MTTardisRenderer());
    }

    public static void update(IGregTechTileEntity tile, byte value, int depth, int rise) {
        if (value < 1 || value > 10) {
            ACTIVE.remove(tile);
            return;
        }
        ForgeDirection back = tile.getFrontFacing()
            .getOpposite();
        TileEntityEyeOfHarmony eye = new TileEntityEyeOfHarmony();
        eye.setWorldObj(tile.getWorld());
        eye.xCoord = tile.getXCoord() + depth * back.offsetX;
        eye.yCoord = tile.getYCoord() + rise;
        eye.zCoord = tile.getZCoord() + depth * back.offsetZ;
        eye.setTier(value - 1);
        eye.setStarSize(0.4 + Math.min(8, value - 1) / 8.0);
        ACTIVE.put(tile, eye);
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world.isRemote) ACTIVE.clear();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        if (ACTIVE.isEmpty()) return;
        World world = Minecraft.getMinecraft().theWorld;
        if (world == null) return;
        ACTIVE.entrySet()
            .removeIf(entry -> {
                IGregTechTileEntity tile = entry.getKey();
                return tile == null || tile.isDead()
                    || tile.getWorld() != world
                    || !world.blockExists(tile.getXCoord(), tile.getYCoord(), tile.getZCoord())
                    || world.getTileEntity(tile.getXCoord(), tile.getYCoord(), tile.getZCoord()) != tile;
            });
        for (TileEntityEyeOfHarmony eye : ACTIVE.values()) {
            TileEntityRendererDispatcher.instance.renderTileEntityAt(
                eye,
                eye.xCoord - RenderManager.renderPosX,
                eye.yCoord - RenderManager.renderPosY,
                eye.zCoord - RenderManager.renderPosZ,
                event.partialTicks);
        }
    }
}
