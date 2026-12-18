package com.GTLeisure.common.wireless;

import net.minecraft.item.ItemStack;

import com.GTLeisure.common.wireless.gui.WirelessNetworkPickerGui;

import cpw.mods.fml.common.registry.GameRegistry;

/**
 * Registration of the wireless ME network content, the 1.7.10 counterpart of GTLCore's
 * {@code GTLWirelessAeContent}: one place that owns the block, its tile entity, the binding tool and the runtime's
 * lifecycle hooks. GTLeisure's own lifecycle entry calls {@link #preInit()} and {@link #registerBlocks()}.
 *
 * <p>
 * The block is a plain {@code BlockContainer} (not a GT MetaTileEntity): its tile entity is an AE2
 * {@link appeng.tile.grid.AENetworkTile} so AE2 itself manages the grid node's lifecycle, which is what makes the
 * core's single exposed side behave exactly like a cable.
 */
public final class WirelessContent {

    /** New registry names owned by the independent {@code gtleisure} mod id. */
    public static final String ITEM_NAME = "wireless_network_binding_tool";
    public static final String BLOCK_NAME = "wireless_network_core";

    private static boolean preInitialised;

    private WirelessContent() {}

    /** Items, GUI factories, packet-free runtime handlers and event listeners. Called from the proxy's preInit. */
    public static void preInit() {
        if (preInitialised) return;
        preInitialised = true;

        GameRegistry.registerItem(WirelessNetworkBindingTool.INSTANCE, ITEM_NAME);

        // The tool's dedicated Baubles accessory slot (GTLCore's Curios `wireless_connector` slot). Baubles Expanded
        // only accepts slot registration during pre-init, which is exactly where this runs.
        WirelessBaubles.init();

        // The picker is a SimpleGuiFactory, which registers itself in its constructor.
        WirelessNetworkPickerGui.init();
        // Shift + left click unbind.
        WirelessToolEvents.init();
        // Server tick maintenance of every wireless link.
        WirelessNetworkRuntime.init();
    }

    /** The block, its item and its tile entity. Called from GTLeisure's postInit. */
    public static void registerBlocks() {
        GameRegistry.registerBlock(WirelessNetworkCoreBlock.INSTANCE, WirelessNetworkCoreItemBlock.class, BLOCK_NAME);
        // Primary id is new; the old MessTech id loads existing chunks and is silently rewritten on the next save.
        GameRegistry.registerTileEntityWithAlternatives(
            WirelessNetworkCoreTile.class,
            WirelessNetworkCoreTile.TE_ID,
            WirelessNetworkCoreTile.LEGACY_TE_ID);
    }

    /** The core's item stack, for recipes and messages. */
    public static ItemStack coreStack() {
        return new ItemStack(WirelessNetworkCoreBlock.INSTANCE, 1, 0);
    }

    /** The binding tool's item stack. */
    public static ItemStack toolStack() {
        return new ItemStack(WirelessNetworkBindingTool.INSTANCE, 1, 0);
    }
}
