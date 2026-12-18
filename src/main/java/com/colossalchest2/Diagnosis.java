package com.colossalchest2;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.S2APacketParticles;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/** Diagnostic only. Never use the approximate bounds of a connected component to bind or break a chest. */
final class Diagnosis {

    private record Pos(int x, int y, int z) {}

    static void explain(EntityPlayer player, ChestTile origin) {
        World world = player.worldObj;
        Set<Pos> visited = new HashSet<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>();
        List<Pos> cores = new ArrayList<>();
        int x0 = origin.xCoord, x1 = x0, y0 = origin.yCoord, y1 = y0, z0 = origin.zCoord, z1 = z0;
        queue.add(new Pos(x0, y0, z0));
        while (!queue.isEmpty() && visited.size() < 4096) {
            Pos p = queue.removeFirst();
            if (!visited.add(p) || !world.blockExists(p.x, p.y, p.z)
                || !(world.getTileEntity(p.x, p.y, p.z) instanceof ChestTile tile)
                || tile.core() != null) continue;
            if (tile instanceof CoreTile) cores.add(p);
            x0 = Math.min(x0, p.x);
            y0 = Math.min(y0, p.y);
            z0 = Math.min(z0, p.z);
            x1 = Math.max(x1, p.x);
            y1 = Math.max(y1, p.y);
            z1 = Math.max(z1, p.z);
            for (ForgeDirection d : ForgeDirection.VALID_DIRECTIONS)
                queue.add(new Pos(p.x + d.offsetX, p.y + d.offsetY, p.z + d.offsetZ));
        }
        if (cores.isEmpty()) {
            message(player, "no_core");
            return;
        }
        if (cores.size() > 1) {
            message(player, "multiple_cores", cores.size());
            highlight(player, cores);
            return;
        }
        Pos center = cores.get(0);
        CoreTile core = (CoreTile) world.getTileEntity(center.x, center.y, center.z);
        int n = x1 - x0 + 1;
        if (n != y1 - y0 + 1 || n != z1 - z0 + 1) message(player, "not_cube", n, y1 - y0 + 1, z1 - z0 + 1);
        else if (n < 2) message(player, "too_small");
        else if (n > core.block().tier.maxSize) message(player, "too_large", n, core.block().tier.maxSize);
        else if (!world.checkChunksExist(x0, y0, z0, x1, y1, z1))
            player.addChatMessage(new ChatComponentTranslation("command.colossalchests2.build.not_loaded"));
        else {
            int missing = 0, wrong = 0, inside = 0;
            List<Pos> issues = new ArrayList<>();
            for (int i = x0; i <= x1; i++) for (int j = y0; j <= y1; j++) for (int k = z0; k <= z1; k++) {
                if (!Shape.shell(i - x0, j - y0, k - z0, n)) {
                    if (world.isAirBlock(i, j, k)) continue;
                    inside++;
                } else
                    if (!(world.getTileEntity(i, j, k) instanceof ChestTile member) || member.core() != null) missing++;
                else if (member.block().tier != null && member.block().tier != core.block().tier) wrong++;
                else continue;
                issues.add(new Pos(i, j, k));
            }
            if (issues.isEmpty()) {
                core.validateShape();
                message(player, "none");
            } else {
                message(player, "blocks", missing, wrong, inside);
                highlight(player, issues);
            }
        }
    }

    private static void message(EntityPlayer p, String key, Object... args) {
        p.addChatMessage(new ChatComponentTranslation("chest.colossalchests2.diagnosis." + key, args));
    }

    private static void highlight(EntityPlayer player, List<Pos> problems) {
        if (!(player instanceof EntityPlayerMP p)) return;
        for (Pos pos : problems.subList(0, Math.min(64, problems.size()))) p.playerNetServerHandler
            .sendPacket(new S2APacketParticles("reddust", pos.x + .5f, pos.y + .5f, pos.z + .5f, .3f, .3f, .3f, 0, 8));
    }
}
