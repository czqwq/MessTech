/* SPDX-License-Identifier: MIT */

package li.cil.oc2.item;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.bus.BusCable;

public final class DeviceBlockItem extends ItemBlock {

    private final String kind;

    public DeviceBlockItem(Block block) {
        super(block);
        kind = Content.id(block);
        if ("computer".equals(kind)) setMaxStackSize(1);
    }

    public String kind() {
        return kind;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        if ("bus_cable".equals(kind)) {
            ForgeDirection face = ForgeDirection.getOrientation(side);
            if (BusCable.addCore(stack, player, world, x, y, z)
                || BusCable.addCore(stack, player, world, x + face.offsetX, y + face.offsetY, z + face.offsetZ))
                return true;
        }
        if ("computer".equals(kind) && !validParts(stack)) {
            if (!world.isRemote)
                player.addChatMessage(new net.minecraft.util.ChatComponentTranslation("message.oc2.case_invalid"));
            return true;
        }
        return super.onItemUse(stack, player, world, x, y, z, side, hitX, hitY, hitZ);
    }

    private static boolean validParts(ItemStack stack) {
        if (!stack.hasTagCompound()) return true;
        NBTTagList parts = stack.getTagCompound()
            .getTagList("Hardware", 10);
        int occupied = 0;
        for (int i = 0; i < parts.tagCount(); ++i) {
            NBTTagCompound part = parts.getCompoundTagAt(i);
            ItemStack item = ItemStack.loadItemStackFromNBT(part);
            int slot = part.getByte("Slot") & 255;
            if (item == null || item.stackSize != 1
                || !Content.accepts(false, slot, item)
                || (occupied & (1 << slot)) != 0) return false;
            occupied |= 1 << slot;
        }
        return true;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean func_150936_a(World world, int x, int y, int z, int side, EntityPlayer player, ItemStack stack) {
        if ("bus_cable".equals(kind)) {
            ForgeDirection face = ForgeDirection.getOrientation(side);
            if (BusCable.canAddCore(world, x, y, z)
                || BusCable.canAddCore(world, x + face.offsetX, y + face.offsetY, z + face.offsetZ)) return true;
        }
        return super.func_150936_a(world, x, y, z, side, player, stack);
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        if ("computer".equals(kind) && stack.hasTagCompound()
            && stack.getTagCompound()
                .getBoolean("Preconfigured")) {
            return StatCollector.translateToLocal("block.oc2.computer.preconfigured");
        }
        return super.getItemStackDisplayName(stack);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        lines.add(StatCollector.translateToLocal("block.oc2." + kind + ".desc"));
        if ("computer".equals(kind)) lines.add(StatCollector.translateToLocal("tooltip.oc2.case_controls"));
        if (!stack.hasTagCompound()) return;
        NBTTagCompound tag = stack.getTagCompound();
        if (tag.hasKey("Energy", 3))
            lines.add(StatCollector.translateToLocalFormatted("tooltip.oc2.energy", tag.getInteger("Energy") + " RF"));
        if (!"computer".equals(kind)) return;
        NBTTagList parts = tag.getTagList("Hardware", 10);
        for (int i = 0; i < Math.min(parts.tagCount(), 14); ++i) {
            NBTTagCompound part = parts.getCompoundTagAt(i);
            ItemStack item = ItemStack.loadItemStackFromNBT(part);
            if (Content.accepts(false, part.getByte("Slot") & 255, item)) lines.add("  " + item.getDisplayName());
        }
    }
}
