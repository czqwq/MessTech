package com.refinedmods.refinedstorage.legacy.menu;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants.NBT;
import net.minecraftforge.common.util.FakePlayer;

import com.refinedmods.refinedstorage.legacy.RSBlock;
import com.refinedmods.refinedstorage.legacy.RSContent;
import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;
import com.refinedmods.refinedstorage.legacy.RefinedStorage;
import com.refinedmods.refinedstorage.legacy.automation.RegulatorContainer;
import com.refinedmods.refinedstorage.legacy.device.DeviceContainer;
import com.refinedmods.refinedstorage.legacy.grid.GridContainer;
import com.refinedmods.refinedstorage.legacy.monitor.MonitorContainer;
import com.refinedmods.refinedstorage.legacy.power.RSEnergy;
import com.refinedmods.refinedstorage.legacy.security.RSAccess;
import com.refinedmods.refinedstorage.legacy.wireless.RSShortcuts;
import com.refinedmods.refinedstorage.legacy.wireless.RSWireless;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.IGuiHandler;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

/** The server chooses the menu and the exact device. Clients never send a world address or an inventory handle. */
public final class RSMenu implements IGuiHandler {

    private static final String DISK = "Disk";
    private static final int HELD = 1;
    private static final int SHORTCUT = 2;
    private static final int MONITOR_CRAFTING = 3;
    private static final int FIRST_BLOCK = 32;
    private static final List<String> BLOCK_IDS = new ArrayList<>();
    private static final String[] HANDHELD_IDS = { "portable_grid", "creative_portable_grid", "wireless_grid",
        "creative_wireless_grid", "wireless_autocrafting_monitor", "creative_wireless_autocrafting_monitor",
        "regulator_upgrade" };

    static SimpleNetworkWrapper channel;
    private static int generation;

    private RSMenu() {}

    public static void register() {
        if (channel != null) return;
        for (RSBlock block : RSContent.blocks()) BLOCK_IDS.add(block.id);
        RSMenu handler = new RSMenu();
        NetworkRegistry.INSTANCE.registerGuiHandler(RefinedStorage.INSTANCE, handler);
        FMLCommonHandler.instance()
            .bus()
            .register(handler);
        channel = NetworkRegistry.INSTANCE.newSimpleChannel(RefinedStorage.MODID);
        channel.registerMessage(MenuPackets.RequestHandler.class, MenuPackets.Request.class, 0, Side.SERVER);
        channel.registerMessage(MenuPackets.UpdateHandler.class, MenuPackets.Update.class, 1, Side.CLIENT);
        RSShortcuts.register(channel, 2);
        RSEnergy.register(channel, 3);
    }

    public static void shutdown() {
        RSContext.shutdown();
        RSShortcuts.clear();
    }

    @SubscribeEvent
    public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP && event.player.openContainer instanceof RSContainer container) {
            container.context.close();
        }
    }

    public static boolean open(EntityPlayer player, RSNode node) {
        if (node == null) return false;
        int index = BLOCK_IDS.indexOf(node.id);
        return index >= 0 && openBlock(player, node, FIRST_BLOCK + index);
    }

    public static boolean openCrafting(EntityPlayer player, RSNode node) {
        return node != null && node.is("storage_monitor") && openBlock(player, node, MONITOR_CRAFTING);
    }

    private static boolean openBlock(EntityPlayer player, RSNode node, int type) {
        if (player == null || node.getWorldObj() != player.worldObj
            || player.worldObj.isRemote
            || RSNode.at(player.worldObj, node.xCoord, node.yCoord, node.zCoord) != node) return false;
        return launch(player, type, node.xCoord, node.yCoord, node.zCoord);
    }

    public static boolean openWireless(EntityPlayer player, RSNode anchor) {
        return wireless(player, anchor, player.inventory.currentItem, HELD);
    }

    public static boolean openWireless(EntityPlayer player, RSNode anchor, int slot) {
        return wireless(player, anchor, slot, SHORTCUT);
    }

    private static boolean wireless(EntityPlayer player, RSNode anchor, int slot, int type) {
        if (player.worldObj.isRemote || anchor == null || !inventorySlot(slot)) return false;
        ItemStack stack = player.inventory.getStackInSlot(slot);
        if (RSWireless.anchor(stack) != anchor) return false;
        return handheld(player, stack, slot, type);
    }

    public static boolean openPortable(EntityPlayer player, ItemStack stack) {
        return RSContent.isPortable(RSContent.id(stack)) && handheld(player, stack, player.inventory.currentItem, HELD);
    }

    public static boolean openPortable(EntityPlayer player, ItemStack stack, int slot) {
        return RSContent.isPortable(RSContent.id(stack)) && handheld(player, stack, slot, SHORTCUT);
    }

    public static boolean openRegulator(EntityPlayer player, ItemStack stack) {
        return "regulator_upgrade".equals(RSContent.id(stack))
            && handheld(player, stack, player.inventory.currentItem, HELD);
    }

    private static boolean inventorySlot(int slot) {
        return slot >= 0 && slot < 36;
    }

    private static boolean handheld(EntityPlayer player, ItemStack stack, int slot, int type) {
        if (player.worldObj.isRemote || !inventorySlot(slot)
            || stack == null
            || stack.stackSize != 1
            || player.inventory.getStackInSlot(slot) != stack) return false;
        String id = RSContent.id(stack);
        for (int i = 0; i < HANDHELD_IDS.length; i++) {
            if (HANDHELD_IDS[i].equals(id)) return launch(player, type, slot, i, 0);
        }
        return false;
    }

    private static boolean launch(EntityPlayer player, int type, int x, int y, int z) {
        if (!(player instanceof EntityPlayerMP) || player instanceof FakePlayer
            || !player.isEntityAlive()
            || player.openContainer != player.inventoryContainer) return false;
        // FML sends the full int verbatim in OpenGui. The vanilla window id alone wraps every 100 opens.
        generation = generation >= 0x7FFFFF ? 1 : generation + 1;
        int session = generation << 8 | type;
        player.openGui(RefinedStorage.INSTANCE, session, player.worldObj, x, y, z);
        return player.openContainer instanceof RSContainer container && container.context.session == session;
    }

    @Override
    public Object getServerGuiElement(int session, EntityPlayer player, World world, int x, int y, int z) {
        if (!(player instanceof EntityPlayerMP) || player.worldObj != world || world.isRemote) return null;
        if (session == RSAccess.GUI_CARD) return RSAccess.openCard(player, x);
        return create(session, player, world, x, y, z);
    }

    @Override
    public Object getClientGuiElement(int session, EntityPlayer player, World world, int x, int y, int z) {
        if (world == null || !world.isRemote) return null;
        return ClientMenus.open(session, player, world, x, y, z);
    }

    static RSContainer create(int session, EntityPlayer player, World world, int x, int y, int z) {
        if (session < 256) return null;
        int type = session & 255;
        RSContext context;
        if (type == HELD || type == SHORTCUT) {
            if (!inventorySlot(x) || y < 0 || y >= HANDHELD_IDS.length) return null;
            ItemStack stack = player.inventory.getStackInSlot(x);
            String id = HANDHELD_IDS[y];
            if (!world.isRemote && (!id.equals(RSContent.id(stack)) || stack.stackSize != 1)) return null;
            RSNode node;
            if (RSContent.isWireless(id) && !world.isRemote) {
                node = RSWireless.anchor(stack);
                if (node == null) return null;
            } else {
                // Handheld and client proxy nodes are never placed, ticked or registered with a network.
                node = new RSNode(id);
                node.yCoord = -1;
                node.data.setBoolean("handheld", true);
                node.setWorldObj(world);
                if (RSContent.isPortable(id)) {
                    readPortable(node, stack);
                    if (!world.isRemote && stack.hasTagCompound()
                        && stack.getTagCompound()
                            .hasKey(DISK)
                        && node.getStackInSlot(0) == null) return null;
                }
            }
            String menu = id.startsWith("creative_") ? id.substring("creative_".length()) : id;
            context = new RSContext(player, node, menu, session, x, type == SHORTCUT);
        } else {
            int index = type - FIRST_BLOCK;
            if (type != MONITOR_CRAFTING && (index < 0 || index >= BLOCK_IDS.size())) return null;
            String id = type == MONITOR_CRAFTING ? "storage_monitor" : BLOCK_IDS.get(index);
            RSNode node = RSNode.at(world, x, y, z);
            if (node == null || !node.is(id)) {
                if (!world.isRemote) return null;
                // Keep the correct number and order of slots even if tile sync is a packet behind OpenGui.
                node = new RSNode(id);
                node.setWorldObj(world);
                node.xCoord = x;
                node.yCoord = y;
                node.zCoord = z;
            }
            String menu = type == MONITOR_CRAFTING ? "grid" : RSContent.isPortable(id) ? "portable_grid" : id;
            context = new RSContext(player, node, menu, session, -1, false);
        }
        if (!context.valid()) return null;
        RSContainer container = switch (context.id) {
            case "grid", "crafting_grid", "pattern_grid", "portable_grid", "wireless_grid" -> new GridContainer(
                context);
            case "autocrafting_monitor", "wireless_autocrafting_monitor", "autocrafter_manager" -> new MonitorContainer(
                context);
            case "regulator_upgrade" -> new RegulatorContainer(context);
            default -> new DeviceContainer(context);
        };
        container.ensureHotbar();
        return container;
    }

    /**
     * As in PortableGridBlockItem, only the registered disk and its small repository reference travel with the item.
     */
    public static ItemStack disk(ItemStack stack) {
        if (!RSContent.isPortable(RSContent.id(stack)) || !stack.hasTagCompound()
            || !stack.getTagCompound()
                .hasKey(DISK, NBT.TAG_COMPOUND))
            return null;
        RSKey key = RSKey.read(
            stack.getTagCompound()
                .getCompoundTag(DISK));
        ItemStack disk = key == null ? null : key.item(1);
        return RSContent.isDisk(RSContent.id(disk)) ? disk : null;
    }

    public static void readPortable(RSNode node, ItemStack stack) {
        if (RSContent.isPortable(node.id) && node.id.equals(RSContent.id(stack))) {
            node.setInventorySlotContents(0, disk(stack));
        }
    }

    static NBTBase diskTag(ItemStack terminal) {
        return terminal != null && terminal.hasTagCompound() ? terminal.getTagCompound()
            .getTag(DISK) : null;
    }

    static boolean canStoreDisk(RSContext context, ItemStack disk) {
        // Check the combined item before taking the disk from its owner. The first mount adds a UUID
        // and usage hint, and a placed grid also picks up its charge and name when dismantled.
        if (disk.stackSize != 1 || !RSContent.isDisk(RSContent.id(disk))) return false;
        RSKey key = RSKey.of(disk);
        if (key == null) return false;
        ItemStack terminal = context.handheld ? context.held() : RSContent.stack(context.node.id, 1);
        if (terminal == null || !context.node.id.equals(RSContent.id(terminal))) return false;
        ItemStack candidate = terminal.copy();
        setDisk(candidate, key);
        return RSContainer.fitsVanilla(candidate, 24 * 1024);
    }

    private static void setDisk(ItemStack stack, RSKey key) {
        if (!stack.hasTagCompound()) stack.setTagCompound(new NBTTagCompound());
        stack.getTagCompound()
            .setTag(DISK, key.write());
    }

    public static void writePortable(RSNode node, ItemStack stack) {
        if (!RSContent.isPortable(node.id) || !node.id.equals(RSContent.id(stack))) return;
        ItemStack disk = node.getStackInSlot(0);
        if (disk != null) {
            RSKey key = RSKey.of(disk);
            if (key == null || !RSContent.isDisk(RSContent.id(disk))) return;
            setDisk(stack, key);
        } else if (stack.hasTagCompound()) {
            stack.getTagCompound()
                .removeTag(DISK);
            if (stack.getTagCompound()
                .hasNoTags()) stack.setTagCompound(null);
        }
    }
}
