package com.refinedmods.refinedstorage.legacy.world;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.ForgeDirection;

import com.mojang.authlib.GameProfile;
import com.refinedmods.refinedstorage.legacy.RSNode;

/** A survival actor for Forge placement, break, harvest and pickup events. */
final class WorldPlayer extends FakePlayer {

    // Forge 1.7.10's FakePlayerFactory caches by profile alone, including across dimensions.
    private static final Map<WorldServer, WeakReference<WorldPlayer>> PLAYERS = new WeakHashMap<>();
    private static final GameProfile PROFILE = new GameProfile(
        UUID.fromString("f534e2ed-3abe-4273-b9ec-ea2ecb31da16"),
        "[RefinedStorage]");

    private boolean busy;
    private ItemStack hand;

    private WorldPlayer(WorldServer world) {
        super(world, PROFILE);
        // ForgeHooks.onBlockBreakEvent sends optimistic and corrective packets even to fake players.
        playerNetServerHandler = new NetHandlerPlayServer(mcServer, new NetworkManager(false), this) {

            @Override
            public void sendPacket(Packet packet) {}
        };
        theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
    }

    static WorldPlayer acquire(WorldServer world, RSNode node, ForgeDirection direction) {
        WeakReference<WorldPlayer> ref = PLAYERS.get(world);
        WorldPlayer player = ref == null ? null : ref.get();
        if (player == null) {
            player = new WorldPlayer(world);
            PLAYERS.put(world, new WeakReference<>(player));
        }
        if (player.busy) return null;
        float yaw = switch (direction) {
            case NORTH -> 180;
            case WEST -> 90;
            case EAST -> -90;
            default -> 0;
        };
        player.setPositionAndRotation(node.xCoord + 0.5, node.yCoord, node.zCoord + 0.5, yaw, -90 * direction.offsetY);
        player.rotationYawHead = yaw;
        player.setSneaking(false);
        player.onGround = true;
        player.busy = true;
        return player;
    }

    @Override
    public ChunkCoordinates getPlayerCoordinates() {
        return new ChunkCoordinates(
            MathHelper.floor_double(posX),
            MathHelper.floor_double(posY),
            MathHelper.floor_double(posZ));
    }

    void hold(ItemStack stack) {
        inventory.currentItem = 0;
        inventory.mainInventory[0] = stack;
        hand = stack;
    }

    void release(RSNode node) {
        try {
            // Return extra drops pushed straight into a player's inventory by modded harvest handlers.
            // The held stack itself is either a synthetic tool or accounted for by the constructor.
            if (openContainer != inventoryContainer) closeScreen();
            for (int i = 0; i < inventory.getSizeInventory(); i++) {
                ItemStack stack = inventory.getStackInSlotOnClosing(i);
                if (stack != null && stack != hand && stack.stackSize > 0) node.drop(stack);
            }
        } finally {
            inventory.clearInventory(null, -1);
            hand = null;
            busy = false;
        }
    }
}
