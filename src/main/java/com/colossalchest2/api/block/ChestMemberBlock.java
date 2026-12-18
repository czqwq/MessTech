package com.colossalchest2.api.block;

import net.minecraft.util.ResourceLocation;

import com.colossalchest2.ChestBlock;
import com.colossalchest2.ChestTile;
import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.api.IChest;

/** An addon wall compatible with every material. Register it with Forge in the owning mod. */
public class ChestMemberBlock extends ChestBlock {

    public final ResourceLocation texture;

    public ChestMemberBlock(ResourceLocation id) {
        super(Part.ADDON, null, id.getResourcePath());
        texture = id;
        setBlockName(id.getResourceDomain() + "." + id.getResourcePath());
        setBlockTextureName(id.toString());
    }

    /** Called at most once per server tick while the wall is part of the shell. */
    public void onChestContentsChanged(ChestTile member, IChest chest) {}
}
