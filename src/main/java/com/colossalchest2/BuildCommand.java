package com.colossalchest2;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.colossalchest2.ColossalChests.Tier;

public class BuildCommand extends CommandBase {

    public String getCommandName() {
        return "colossalchests2";
    }

    public String getCommandUsage(ICommandSender s) {
        return "/colossalchests2 build <wood|copper|iron|gold|diamond|obsidian|netherite> <size> [x y z] [replace]";
    }

    public List getCommandAliases() {
        return List.of("cc2");
    }

    public void processCommand(ICommandSender s, String[] a) {
        boolean replace = a.length > 0 && a[a.length - 1].equals("replace");
        int args = a.length - (replace ? 1 : 0);
        if ((args != 3 && args != 6) || !a[0].equals("build")) throw new WrongUsageException(getCommandUsage(s));
        Tier tier = Tier.find(a[1].toLowerCase(java.util.Locale.ROOT));
        if (tier == null) throw new WrongUsageException("command.colossalchests2.build.unknown_material", a[1]);
        int n = parseIntWithMin(s, a[2], 2);
        if (n > tier.maxSize)
            throw new WrongUsageException("command.colossalchests2.build.too_large", tier.key(), tier.maxSize);
        World w = s.getEntityWorld();
        ChunkCoordinates source = s.getPlayerCoordinates();
        int x, y, z;
        if (args == 6) {
            x = coordinate(s, a[3], source.posX);
            y = coordinate(s, a[4], source.posY);
            z = coordinate(s, a[5], source.posZ);
        } else {
            int turn = s instanceof EntityPlayer p ? MathHelper.floor_double(p.rotationYaw * 4 / 360 + .5) & 3 : 0;
            ForgeDirection dir = new ForgeDirection[] { ForgeDirection.SOUTH, ForgeDirection.WEST, ForgeDirection.NORTH,
                ForgeDirection.EAST }[turn];
            int nearX = source.posX + dir.offsetX * 2 + dir.offsetZ * (n / 2);
            int nearZ = source.posZ + dir.offsetZ * 2 - dir.offsetX * (n / 2);
            x = Math.min(nearX, nearX + (dir.offsetX - dir.offsetZ) * (n - 1));
            z = Math.min(nearZ, nearZ + (dir.offsetZ + dir.offsetX) * (n - 1));
            y = source.posY;
        }
        if (y < 0 || y > w.getHeight() - n
            || x < -30000000
            || z < -30000000
            || x > 30000000 - n
            || z > 30000000 - n
            || !w.checkChunksExist(x, y, z, x + n - 1, y + n - 1, z + n - 1))
            throw new WrongUsageException("command.colossalchests2.build.not_loaded");
        int blocked = 0, bx0 = 0, by0 = 0, bz0 = 0;
        for (int i = x; i < x + n; i++) for (int j = y; j < y + n; j++) for (int k = z; k < z + n; k++) {
            boolean shell = Shape.shell(i - x, j - y, k - z, n);
            if (!w.isAirBlock(i, j, k) && !(shell && w.getBlock(i, j, k)
                .isReplaceable(w, i, j, k)) && blocked++ == 0) {
                bx0 = i;
                by0 = j;
                bz0 = k;
            }
        }
        if (blocked > 0 && !replace)
            throw new WrongUsageException("command.colossalchests2.build.obstructed", blocked, bx0, by0, bz0);
        int midX = x + n / 2, cy = y + n / 2, midZ = z + n / 2;
        int cx = midX, cz = z;
        double nearest = Double.MAX_VALUE;
        double vx = s instanceof EntityPlayer p ? p.posX : source.posX + .5;
        double vz = s instanceof EntityPlayer p ? p.posZ : source.posZ + .5;
        for (int[] side : new int[][] { { midX, z }, { midX, z + n - 1 }, { x, midZ }, { x + n - 1, midZ } }) {
            double distance = Math.hypot(side[0] + .5 - vx, side[1] + .5 - vz);
            if (distance < nearest) {
                nearest = distance;
                cx = side[0];
                cz = side[1];
            }
        }
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) for (int k = 0; k < n; k++) {
            if (x + i == cx && y + j == cy && z + k == cz) continue;
            Block b = Shape.shell(i, j, k, n) ? tier.wall : Blocks.air;
            place(w, x + i, y + j, z + k, b, replace);
        }
        place(w, cx, cy, cz, tier.core, replace);
        if (!(w.getTileEntity(cx, cy, cz) instanceof CoreTile core))
            throw new WrongUsageException("command.colossalchests2.build.not_formed");
        core.validateShape();
        if (!new Shape(x, y, z, n).equals(core.shape))
            throw new WrongUsageException("command.colossalchests2.build.not_formed");
        s.addChatMessage(
            new ChatComponentTranslation("command.colossalchests2.build.success", n, tier.key(), cx, cy, cz));
    }

    private static int coordinate(ICommandSender sender, String value, int origin) {
        if (!value.startsWith("~")) return parseInt(sender, value);
        return value.length() == 1 ? origin : origin + parseIntBounded(sender, value.substring(1), -60000000, 60000000);
    }

    private static void place(World w, int x, int y, int z, Block block, boolean replace) {
        if (w.getBlock(x, y, z) == block) return;
        TileEntity tile = replace ? w.getTileEntity(x, y, z) : null;
        try {
            if (tile instanceof ChestTile member) {
                CoreTile owner = member.core();
                if (owner != null) owner.unform();
                member.swapping = true;
            } else if (tile instanceof MiniTile mini) {
                mini.swapping = true;
            } else if (tile instanceof IInventory inv && tile.getClass()
                .getName()
                .startsWith("net.minecraft.tileentity.")) {
                    for (int i = 0; i < inv.getSizeInventory(); i++) inv.setInventorySlotContents(i, null);
                }
            if (!w.setBlock(x, y, z, block, 0, 3))
                throw new WrongUsageException("command.colossalchests2.build.not_formed");
        } finally {
            if (tile instanceof ChestTile member) member.swapping = false;
            if (tile instanceof MiniTile mini) mini.swapping = false;
        }
    }

    public int getRequiredPermissionLevel() {
        return 2;
    }

    public List addTabCompletionOptions(ICommandSender s, String[] a) {
        if (a.length == 1) return getListOfStringsMatchingLastWord(a, "build");
        if (a.length == 2) return getListOfStringsMatchingLastWord(
            a,
            java.util.Arrays.stream(Tier.values())
                .map(t -> Tier.BUILT_IN.contains(t) ? t.key() : t.id.toString())
                .toArray(String[]::new));
        if (a.length == 4 || a.length == 7) return getListOfStringsMatchingLastWord(a, "replace");
        return List.of();
    }
}
