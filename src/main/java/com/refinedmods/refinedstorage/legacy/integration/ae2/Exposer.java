package com.refinedmods.refinedstorage.legacy.integration.ae2;

import static appeng.util.item.AEItemStackType.ITEM_STACK_TYPE;

import java.util.function.Function;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.refinedmods.refinedstorage.legacy.RSKey;
import com.refinedmods.refinedstorage.legacy.RSNode;

import appeng.api.AEApi;
import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IExternalStorageHandler;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStackType;
import appeng.util.item.AEItemStack;

/** Register before AE's generic IInventory fallback. All faces expose the same item network, never disk slots. */
public final class Exposer implements IExternalStorageHandler {

    final IAEStackType<IAEItemStack> items;
    final IPlayerRegistry players;
    private final Function<ItemStack, RSKey> toRS;
    private final Function<ItemStack, IAEItemStack> toAE;

    Exposer(IAEStackType<IAEItemStack> items, IPlayerRegistry players, Function<ItemStack, RSKey> toRS,
        Function<ItemStack, IAEItemStack> toAE) {
        this.items = items;
        this.players = players;
        this.toRS = toRS;
        this.toAE = toAE;
    }

    public static void register() {
        var registries = AEApi.instance()
            .registries();
        registries.externalStorage()
            .addExternalStorageInterface(
                new Exposer(ITEM_STACK_TYPE, registries.players(), RSKey::of, AEItemStack::create));
    }

    RSKey key(IAEItemStack item) {
        // AE also uses negative change stacks to query the quantity remaining after an extraction.
        ItemStack stack = item.getItemStack();
        if (stack == null) return null;
        stack.stackSize = 1;
        return toRS.apply(stack);
    }

    IAEItemStack stack(RSKey key, long count) {
        try {
            IAEItemStack item = toAE.apply(key.item(1));
            return item == null ? null : item.setStackSize(count);
        } catch (RuntimeException invalidVariant) {
            // Third-party display damage and ore lookups can fail for a removed metadata variant.
            return null;
        }
    }

    @Override
    public boolean canHandle(TileEntity tile, ForgeDirection side, IAEStackType<?> type, BaseActionSource source) {
        // The bus caches this decision even when a controller has not joined the network yet.
        return type == items && tile instanceof RSNode node && node.is("exposer");
    }

    @Override
    public IMEInventory<IAEItemStack> getInventory(TileEntity tile, ForgeDirection side, IAEStackType<?> type,
        BaseActionSource source) {
        return canHandle(tile, side, type, source) ? new ExposerMonitor(this, (RSNode) tile, source) : null;
    }
}
