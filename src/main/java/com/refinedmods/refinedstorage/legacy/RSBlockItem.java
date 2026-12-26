package com.refinedmods.refinedstorage.legacy;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.FakePlayer;

import com.refinedmods.refinedstorage.legacy.menu.RSMenu;
import com.refinedmods.refinedstorage.legacy.world.RSWorld;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class RSBlockItem extends ItemBlock {

    public final String id;

    public RSBlockItem(Block block) {
        super(block);
        id = ((RSBlock) block).id;
        if (RSContent.isStorageBlock(id) || RSContent.isPortable(id) || RSContent.isController(id)) setMaxStackSize(1);
    }

    @Override
    public int getItemStackLimit(ItemStack stack) {
        return stack != null && stack.hasTagCompound()
            && (stack.getTagCompound()
                .hasKey("CraftRecovery") || RSPackedContents.present(stack)
                || stack.getTagCompound()
                    .hasKey("RSAutomation")
                || stack.getTagCompound()
                    .hasKey("rsWorldReturn")) ? 1 : super.getItemStackLimit(stack);
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side, float hx,
        float hy, float hz) {
        if (id.equals("security_manager") && (player == null || player instanceof FakePlayer)) return false;
        if (RSPackedContents.present(stack) && RSPackedContents.decode(id, stack.getTagCompound()) == null)
            return false;
        if (RSContent.isPortable(id) && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("Disk")
            && RSMenu.disk(stack) == null) return false;
        if (RSContent.isPortable(id) && !player.isSneaking()) {
            if (!world.isRemote) RSMenu.openPortable(player, stack);
            return true;
        }
        return super.onItemUse(stack, player, world, x, y, z, side, hx, hy, hz);
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (RSContent.isPortable(id) && !player.isSneaking() && !world.isRemote) RSMenu.openPortable(player, stack);
        if (RSContent.isStorageBlock(id) && player.isSneaking()) return RSItem.disassemble(player, stack, id);
        return stack;
    }

    @Override
    public String getItemStackDisplayName(ItemStack stack) {
        String name = super.getItemStackDisplayName(stack);
        if (RSContent.colorable(id) && stack.hasTagCompound()
            && stack.getTagCompound()
                .hasKey("Color")) {
            int color = stack.getTagCompound()
                .getByte("Color") & 15;
            return StatCollector.translateToLocal("refinedstorage.color." + color) + " " + name;
        }
        return name;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        if (RSContent.isStorageBlock(id)) RSItem.storageInfo(stack, id, lines);
        if (id.equals("exposer")) {
            lines.add(StatCollector.translateToLocal("refinedstorage.tool.exposer"));
            lines.add(StatCollector.translateToLocal("refinedstorage.tool.exposer.access"));
        }
        if (RSPackedContents.present(stack)) {
            ItemStack[] slots = RSPackedContents.decode(id, stack.getTagCompound());
            if (slots == null) lines.add(StatCollector.translateToLocal("refinedstorage.tool.unknown_contents"));
            else {
                for (ItemStack item : slots) {
                    if (item != null) lines.add(
                        StatCollector.translateToLocalFormatted(
                            "refinedstorage.tool.contains",
                            item.stackSize,
                            item.getDisplayName()));
                }
            }
        }
        if (RSContent.isPortable(id)) {
            ItemStack disk = RSMenu.disk(stack);
            if (disk != null) {
                lines.add(disk.getDisplayName());
                RSItem.storageInfo(disk, RSContent.id(disk), lines);
            }
            lines.add(StatCollector.translateToLocal("refinedstorage.tool.portable"));
        }
        if (id.equals("constructor") || id.equals("destructor")) RSWorld.tooltip(stack, lines);
        if (stack.hasTagCompound() && stack.getTagCompound()
            .hasKey("CraftRecovery")) {
            lines.add(StatCollector.translateToLocal("refinedstorage.tool.recovery"));
        }
    }
}
