package com.colossalchest2;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.storage.Stacks;

public final class ChestItemBlock extends ItemBlock {

    private final ChestBlock block;

    public ChestItemBlock(Block block) {
        super(block);
        this.block = (ChestBlock) block;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, net.minecraft.world.World world, int x, int y, int z,
        int side, float hitX, float hitY, float hitZ) {
        if (!world.isRemote && stack.hasTagCompound()
            && !PackedCores.available(
                world,
                stack.getTagCompound()
                    .getCompoundTag(Stacks.CONTENTS))) {
            player.addChatMessage(new net.minecraft.util.ChatComponentTranslation("gui.colossalchests2.unavailable"));
            return false;
        }
        return super.onItemUse(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List lines, boolean advanced) {
        if (block.part == Part.CORE || block.part == Part.WALL) {
            com.colossalchest2.api.MaterialProperties properties = com.colossalchest2.config.TableSync.view()
                .getMaterial(block.tier.id);
            lines.add(
                StatCollector.translateToLocalFormatted(
                    "material.colossalchests2.limits",
                    properties.maxSize(),
                    properties.upgradeSlots()));
        }
        if (stack.hasTagCompound() && stack.getTagCompound()
            .hasKey(Stacks.CONTENTS)) {
            net.minecraft.nbt.NBTTagCompound data = stack.getTagCompound()
                .getCompoundTag(Stacks.CONTENTS);
            boolean packed = data.hasKey(PackedCores.REFERENCE);
            int used = packed ? data.getInteger("occupied")
                : data.getTagList("slots", 10)
                    .tagCount();
            if (packed) lines.add(StatCollector.translateToLocal("gui.colossalchests2.world_bound"));
            lines.add(StatCollector.translateToLocalFormatted("gui.colossalchests2.carried", used));
        }
    }
}
