package com.colossalchest2;

import static com.colossalchest2.ColossalChests.*;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.colossalchest2.storage.Stacks;

public class ChestBlock extends BlockContainer {

    public final Part part;
    public final Tier tier;

    public ChestBlock(Part part, Tier tier, String name) {
        super(Material.rock);
        this.part = part;
        this.tier = tier;
        String domain = tier == null ? ID : tier.id.getResourceDomain();
        setBlockName(domain + "." + name);
        setBlockTextureName(domain + ":" + (part == Part.MINI ? "chest_wall_wood" : name));
        if (part == Part.MINI) setBlockBounds(.35f, 0, .35f, .65f, .30f, .65f);
        setCreativeTab(TAB);
        boolean resistant = tier != null && com.colossalchest2.config.ChestTables.local()
            .getMaterial(tier.id)
            .blastResistant();
        setHardness(resistant ? 50 : 3);
        if (resistant) setResistance(2000);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return part == Part.CORE ? new CoreTile()
            : part == Part.MINI ? new MiniTile() : part.io() ? new PortTile() : new ChestTile();
    }

    @Override
    public boolean hasTileEntity(int meta) {
        return true;
    }

    @Override
    public int getRenderType() {
        return proxy.renderId();
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public int quantityDropped(Random random) {
        return 1;
    }

    @Override
    public Item getItemDropped(int meta, Random random, int fortune) {
        return Item.getItemFromBlock(this);
    }

    @Override
    public boolean canSilkHarvest(World world, EntityPlayer player, int x, int y, int z, int meta) {
        return false;
    }

    @Override
    public java.util.ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        return new java.util.ArrayList<>();
    }

    @Override
    public void onBlockAdded(World world, int x, int y, int z) {
        super.onBlockAdded(world, x, y, z);
        if (!world.isRemote && part != Part.MINI) com.colossalchest2.api.ColossalChestsApi.get()
            .requestValidationNear(world, x, y, z);
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        if (world.isRemote) return;
        if (part == Part.MINI) {
            int turn = net.minecraft.util.MathHelper.floor_double(placer.rotationYaw * 4 / 360 + .5) & 3;
            world.setBlockMetadataWithNotify(x, y, z, new int[] { 2, 5, 3, 4 }[turn], 3);
            if (stack.hasDisplayName() && world.getTileEntity(x, y, z) instanceof MiniTile mini)
                mini.setName(stack.getDisplayName());
        }
        if (part == Part.CORE && stack.hasTagCompound()
            && world.getTileEntity(x, y, z) instanceof CoreTile core
            && stack.getTagCompound()
                .hasKey(Stacks.CONTENTS)) {
            core.restoreContents(
                stack.getTagCompound()
                    .getCompoundTag(Stacks.CONTENTS));
            core.markDirty();
        }
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hx, float hy,
        float hz) {
        TileEntity raw = world.getTileEntity(x, y, z);
        if (raw instanceof MiniTile) {
            if (!world.isRemote) player.openGui(instance, CommonProxy.MINI, world, x, y, z);
            return true;
        }
        if (!(raw instanceof ChestTile tile) || side < 0 || side >= 6) return false;
        CoreTile core = tile.core();
        ItemStack held = player.getHeldItem();
        boolean changing = held != null && held.getItem() == tool;
        if (core == null && held != null && !changing) return false;
        if (world.isRemote) return true;
        if (changing) {
            if (core != null) core.replaceMaterial(player, ChestItem.target(held));
            else Diagnosis.explain(player, tile);
            return true;
        }
        boolean display = part == Part.DISPLAY && tile.enabled(side, 0);
        if (part.functional() && held == null && player.isSneaking()) {
            player.openGui(instance, CommonProxy.WALL + side, world, x, y, z);
        } else if (core == null) {
            Diagnosis.explain(player, tile);
        } else if (display) {
            if (!tile.deposit(player, side, core.storage) && held == null)
                player.openGui(instance, CommonProxy.WALL + side, world, x, y, z);
        } else {
            player.openGui(instance, CommonProxy.CHEST, world, core.xCoord, core.yCoord, core.zCoord);
        }
        return true;
    }

    @Override
    public boolean hasComparatorInputOverride() {
        return true;
    }

    @Override
    public int getComparatorInputOverride(World world, int x, int y, int z, int side) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof MiniTile mini) return net.minecraft.inventory.Container.calcRedstoneFromInventory(mini);
        if (tile instanceof ChestTile member && member.core() != null) {
            if (part == Part.REDSTONE) return member.signal;
            return com.colossalchest2.capability.StorageSignals.getComparatorSignal(member.core().storage);
        }
        return 0;
    }

    @Override
    public boolean removedByPlayer(World world, EntityPlayer player, int x, int y, int z, boolean willHarvest) {
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof ChestTile member) member.breaker = player;
        if (tile instanceof MiniTile mini) mini.creativeBreak = player.capabilities.isCreativeMode;
        try {
            return super.removedByPlayer(world, player, x, y, z, willHarvest);
        } finally {
            if (tile instanceof ChestTile member) member.breaker = null;
            if (tile instanceof MiniTile mini) mini.creativeBreak = false;
        }
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block old, int meta) {
        TileEntity raw = world.getTileEntity(x, y, z);
        if (!world.isRemote && raw instanceof ChestTile tile && !tile.swapping) {
            EntityPlayer player = tile.breaker;
            ItemStack stack = new ItemStack(this);
            if (tile instanceof CoreTile core) {
                NBTTagCompound data = core.contents();
                if (!data.hasNoTags() && !world.restoringBlockSnapshots
                    && world.getGameRules()
                        .getGameRuleBooleanValue("doTileDrops")) {
                    NBTTagCompound itemData = new NBTTagCompound();
                    itemData.setTag(Stacks.CONTENTS, PackedCores.pack(world, data));
                    stack.setTagCompound(itemData);
                }
            }
            CoreTile owner = tile.core();
            if (owner != null) owner.unform();
            if (player == null || !player.capabilities.isCreativeMode || stack.hasTagCompound()) {
                ForgeDirection face = player != null && part == Part.CORE ? towards(player, x, y, z)
                    : ForgeDirection.UNKNOWN;
                dropBlockAsItem(world, x + face.offsetX, y + face.offsetY, z + face.offsetZ, stack);
            }
        } else if (!world.isRemote && raw instanceof MiniTile mini && !mini.swapping) {
            for (int slot = 0; slot < mini.getSizeInventory(); slot++) {
                ItemStack stored = mini.getStackInSlotOnClosing(slot);
                if (stored != null) dropBlockAsItem(world, x, y, z, stored);
            }
            if (!mini.creativeBreak) {
                ItemStack stack = new ItemStack(this);
                if (mini.hasCustomInventoryName()) stack.setStackDisplayName(mini.getInventoryName());
                dropBlockAsItem(world, x, y, z, stack);
            }
        }
        super.breakBlock(world, x, y, z, old, meta);
    }

    private static ForgeDirection towards(EntityPlayer player, int x, int y, int z) {
        double dx = player.posX - x - .5, dy = player.posY + player.getEyeHeight() - y - .5, dz = player.posZ - z - .5;
        if (Math.abs(dy) > Math.max(Math.abs(dx), Math.abs(dz)))
            return dy > 0 ? ForgeDirection.UP : ForgeDirection.DOWN;
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? ForgeDirection.EAST : ForgeDirection.WEST;
        return dz > 0 ? ForgeDirection.SOUTH : ForgeDirection.NORTH;
    }

    @Override
    public int getMobilityFlag() {
        return 0;
    }

    @Override
    public boolean canProvidePower() {
        return part == Part.REDSTONE;
    }

    @Override
    public int isProvidingWeakPower(IBlockAccess world, int x, int y, int z, int side) {
        if (part != Part.REDSTONE) return 0;
        TileEntity tile = world.getTileEntity(x, y, z);
        return tile instanceof ChestTile chest && chest.core() != null ? chest.signal : 0;
    }
}
