package com.refinedmods.refinedstorage.legacy.world;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import net.minecraft.init.Items;
import net.minecraft.item.ItemBucket;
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
    private boolean bucket;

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
        bucket = false;
    }

    void holdBucket(ItemStack stack) {
        hold(stack);
        bucket = true;
    }

    /** A cancellation handler may have changed hotbar selection or moved the stack to a different slot. */
    boolean reclaim(ItemStack stack) {
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            if (inventory.getStackInSlot(i) == stack) {
                inventory.setInventorySlotContents(i, null);
                return true;
            }
        }
        if (inventory.getItemStack() != stack) return false;
        inventory.setItemStack(null);
        return true;
    }

    void release(RSNode node) {
        try {
            // Return extra drops pushed straight into a player's inventory by modded harvest handlers.
            // The held stack itself is either a synthetic tool or accounted for by the constructor.
            if (openContainer != inventoryContainer) closeScreen();
            ItemStack cursor = inventory.getItemStack();
            inventory.setItemStack(null);
            if (cursor != null && cursor != hand && cursor.stackSize > 0) node.drop(cursor);
            for (int i = 0; i < inventory.getSizeInventory(); i++) {
                ItemStack stack = inventory.getStackInSlotOnClosing(i);
                if (stack == null || stack == hand || stack.stackSize <= 0) continue;
                // There is no physical bucket in the network. A handler that swaps the hand for its
                // empty/filled counterpart must not pay that synthetic container out as another drop.
                if (bucket && i == 0
                    && (stack.getItem() == Items.bucket || stack.getItem() instanceof ItemBucket
                        || ItemStack.areItemStacksEqual(stack, hand)))
                    continue;
                node.drop(stack);
            }
        } finally {
            inventory.clearInventory(null, -1);
            hand = null;
            bucket = false;
            busy = false;
        }
    }
}
