package com.colossalchest2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;

import cpw.mods.fml.common.network.IGuiHandler;

public class CommonProxy implements IGuiHandler {

    public static final int CHEST = 1, TOOL = 2, MINI = 3, WALL = 4;

    public void init() {}

    public ChestContainer openChest() {
        return null;
    }

    public int renderId() {
        return 0;
    }

    public Object getServerGuiElement(int id, EntityPlayer p, World w, int x, int y, int z) {
        if (id == TOOL) return new ToolContainer(p);
        if (id == MINI && w.getTileEntity(x, y, z) instanceof MiniTile mini) return new MiniContainer(p, mini);
        if (id == CHEST && w.getTileEntity(x, y, z) instanceof CoreTile core) return new ChestContainer(p, core);
        if (id >= WALL && id < WALL + 6
            && w.getTileEntity(x, y, z) instanceof ChestTile tile
            && tile.block().part.functional()) return new WallContainer(p, tile, id - WALL);
        return null;
    }

    public Object getClientGuiElement(int id, EntityPlayer p, World w, int x, int y, int z) {
        return null;
    }
}
